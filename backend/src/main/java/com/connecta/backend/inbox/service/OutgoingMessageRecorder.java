package com.connecta.backend.inbox.service;

import com.connecta.backend.config.AttachmentMirrorProperties;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageAttachmentRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.meta.service.ChannelSendFailedException;
import com.connecta.backend.meta.service.MessagingWindowClosedException;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.user.domain.User;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The short database step of sending a reply, run after Meta accepted the message. It is its own bean so the
 * {@code @Transactional} proxy applies when {@link OutgoingMessageService} or {@link OutgoingAttachmentService}
 * calls it, and each call is one short transaction. Entities are loaded here, never passed in, so nothing is used
 * lazily outside a transaction.
 *
 * <p>A send that did not end with Meta's message id is recorded too: a refusal from Meta as FAILED with its reason
 * ({@link #recordRefused}), an unknown outcome as PENDING ({@link #recordPending}). A refusal before Meta was asked
 * (reply window checked by {@link MessagingEligibilityService}, no connected account) records nothing.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutgoingMessageRecorder {

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final MessageAttachmentRepository attachments;
    private final ActiveCaller activeCaller;
    private final ApplicationEventPublisher publisher;
    private final Clock clock;
    private final AttachmentMirrorProperties settings;

    /**
     * How far apart in time an unconfirmed send and Meta's copy of it (echo or sync) may be to count as the same
     * message. Covers the Meta read timeout (20s by default) with room for clock skew.
     */
    static final Duration ECHO_MATCH_WINDOW = Duration.ofMinutes(5);

    /**
     * Stores the sent text message. When the webhook echo stored it first, that row is attributed to the agent
     * instead. A unique-constraint failure (the echo committed in between) surfaces as
     * {@link org.springframework.dao.DataIntegrityViolationException} and rolls this transaction back.
     */
    @Transactional
    public MessageResponse record(String subject, UUID organizationId, UUID conversationId, String externalId,
            String text) {
        return store(subject, organizationId, conversationId, externalId, text, List.of());
    }

    /**
     * Stores the sent attachment as a message labelled with its kind ({@code [Photo]} ...) plus its attachment
     * row. Same echo handling as {@link #record}.
     */
    @Transactional
    public MessageResponse recordAttachment(String subject, UUID organizationId, UUID conversationId,
            String externalId, OutgoingAttachment attachment) {
        return store(subject, organizationId, conversationId, externalId, attachment.kind().label(),
                List.of(attachment));
    }

    /** Attributes the already stored message in a fresh transaction. Empty when no such row exists. */
    @Transactional
    public Optional<MessageResponse> attributeStored(String subject, UUID organizationId, String externalId) {
        return attributeExisting(subject, organizationId, externalId, List.of());
    }

    /**
     * Attributes the already stored attachment message in a fresh transaction; adds the sent attachment only when
     * the echo carried none. Empty when no such row exists.
     */
    @Transactional
    public Optional<MessageResponse> attributeStored(String subject, UUID organizationId, String externalId,
            OutgoingAttachment attachment) {
        return attributeExisting(subject, organizationId, externalId, List.of(attachment));
    }

    /**
     * Stores a send Meta refused as FAILED, with the reason: the reply window or policy
     * ({@link MessagingWindowClosedException}) or any other rejection ({@link ChannelSendFailedException}). Any
     * other failure means Meta was never asked, so nothing is stored. The row has no Meta id and no attachment
     * (the file of a refused attachment is deleted).
     */
    @Transactional
    public void recordRefused(String subject, UUID organizationId, UUID conversationId, String body,
            RuntimeException failure) {
        MessageFailureReason reason;
        if (failure instanceof MessagingWindowClosedException) {
            reason = MessageFailureReason.WINDOW_CLOSED;
        } else if (failure instanceof ChannelSendFailedException) {
            reason = MessageFailureReason.SEND_FAILED;
        } else {
            return;
        }
        User agent = activeCaller.load(subject);
        Conversation conversation = conversations.findByIdAndOrganizationId(conversationId, organizationId)
                .orElseThrow(ConversationNotFoundException::new);
        publish(messages.save(Message.failedOutbound(conversation, agent, body, clock.instant(), reason)));
    }

    /**
     * Stores a send whose outcome is unknown as PENDING, so the agent sees it was attempted. When Meta's echo of
     * the same text already arrived (an agent-less outbound row in this conversation within
     * {@link #ECHO_MATCH_WINDOW}), that row is attributed to the agent instead, so no duplicate shows. Otherwise
     * {@link IncomingMessageService} confirms this row when the echo or the sync arrives later.
     */
    @Transactional
    public void recordPending(String subject, UUID organizationId, UUID conversationId, String body,
            List<OutgoingAttachment> sent) {
        User agent = activeCaller.load(subject);
        Conversation conversation = conversations.findByIdAndOrganizationId(conversationId, organizationId)
                .orElseThrow(ConversationNotFoundException::new);
        Instant now = clock.instant();
        Optional<Message> echoed = messages
                .findFirstByOrganizationIdAndConversationIdAndDirectionAndSentByUserIsNullAndBodyAndSentAtBetweenOrderBySentAtAsc(
                        organizationId, conversationId, MessageDirection.OUTBOUND, body,
                        now.minus(ECHO_MATCH_WINDOW), now.plus(ECHO_MATCH_WINDOW));
        if (echoed.isPresent()) {
            attribute(echoed.get(), agent, sent);
            return;
        }
        Message saved = messages.save(Message.pendingOutbound(conversation, agent, body, now));
        saveAttachments(saved, sent);
        publish(saved);
    }

    /** A failed record never replaces the send failure: it is logged and attached to it. */
    static void recordQuietly(Runnable record, RuntimeException sendFailure) {
        try {
            record.run();
        } catch (RuntimeException e) {
            log.warn("Could not record the unsent message: {}", e.getClass().getSimpleName());
            sendFailure.addSuppressed(e);
        }
    }

    private MessageResponse store(String subject, UUID organizationId, UUID conversationId, String externalId,
            String text, List<OutgoingAttachment> sent) {
        User agent = activeCaller.load(subject);
        Optional<Message> echoed = messages.findByOrganizationIdAndExternalMessageId(organizationId, externalId);
        if (echoed.isPresent()) {
            return attribute(echoed.get(), agent, sent);
        }
        Conversation conversation = conversations.findByIdAndOrganizationId(conversationId, organizationId)
                .orElseThrow(ConversationNotFoundException::new);
        Instant now = clock.instant();
        Message saved = messages.saveAndFlush(Message.outbound(conversation, agent, externalId, text, now));
        List<MessageAttachment> files = saveAttachments(saved, sent);
        conversation.recordMessageAt(now);
        // A member who replies has read the thread.
        conversation.markRead();
        publish(saved);
        return MessageResponse.from(saved, files, linksExpireBefore());
    }

    private Optional<MessageResponse> attributeExisting(String subject, UUID organizationId, String externalId,
            List<OutgoingAttachment> sent) {
        User agent = activeCaller.load(subject);
        return messages.findByOrganizationIdAndExternalMessageId(organizationId, externalId)
                .map(stored -> attribute(stored, agent, sent));
    }

    /** The echo row is kept (no duplicate); its own attachments win, the sent ones fill in only when it has none. */
    private MessageResponse attribute(Message stored, User agent, List<OutgoingAttachment> sent) {
        List<MessageAttachment> files = attachments
                .findByMessage(stored.getOrganization().getId(), List.of(stored.getId()))
                .getOrDefault(stored.getId(), List.of());
        if (files.isEmpty()) {
            files = saveAttachments(stored, sent);
        }
        if (stored.attributeTo(agent)) {
            log.info("The webhook echo stored a sent message first; attributed it to the sender");
            publish(stored);
        }
        return MessageResponse.from(stored, files, linksExpireBefore());
    }

    private List<MessageAttachment> saveAttachments(Message message, List<OutgoingAttachment> sent) {
        if (sent.isEmpty()) {
            return List.of();
        }
        return attachments.saveAll(sent.stream().map(file -> stored(message, file)).toList());
    }

    private static MessageAttachment stored(Message message, OutgoingAttachment file) {
        MessageAttachment attachment = new MessageAttachment(message, file.kind(), file.url(), file.fileName(),
                file.contentType());
        if (file.storedFileId() != null) {
            attachment.storedAs(file.storedFileId());
        }
        return attachment;
    }

    private Instant linksExpireBefore() {
        return clock.instant().minus(settings.mirrorMaxAge());
    }

    private void publish(Message message) {
        publisher.publishEvent(new MessageReceivedEvent(message.getOrganization().getId(),
                message.getConversation().getId(), message.getId(), message.getConversation().getChannel(),
                message.getDirection(), false));
    }
}
