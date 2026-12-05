package com.connecta.backend.inbox.service;

import com.connecta.backend.config.AttachmentMirrorProperties;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageAttachmentRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.user.domain.User;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one short database step of sending a reply: store it as QUEUED, with its attachment row, in a single
 * transaction (it is its own bean so the {@code @Transactional} proxy applies when {@link OutgoingMessageService}
 * or {@link OutgoingAttachmentService} calls it). Meta is not called here: {@link OutboundMessageQueued} is
 * published inside the transaction and {@link OutboundMessagePublisher} puts the id on the broker after the commit.
 * Entities are loaded here, never passed in, so nothing is used lazily outside a transaction.
 */
@Service
@RequiredArgsConstructor
public class OutgoingMessageRecorder {

    /**
     * How far apart in time an unconfirmed send and Meta's copy of it (echo or sync) may be to count as the same
     * message. Covers the Meta read timeout (20s by default) and the retries of a throttled reply, with room for
     * clock skew.
     */
    static final Duration ECHO_MATCH_WINDOW = Duration.ofMinutes(5);

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final MessageAttachmentRepository attachments;
    private final ActiveCaller activeCaller;
    private final ApplicationEventPublisher publisher;
    private final Clock clock;
    private final AttachmentMirrorProperties settings;

    /**
     * Stores the reply as QUEUED, with its attachment row when it has a file, and marks the conversation read (a
     * member who replies has read the thread).
     */
    @Transactional
    public MessageResponse recordQueued(String subject, UUID organizationId, UUID conversationId, String body,
            List<OutgoingAttachment> sent) {
        return recordQueued(subject, organizationId, conversationId, body, sent, null);
    }

    /** The same, named by the sender's own id: a second send with it is answered by {@link #replay}. */
    @Transactional
    public MessageResponse recordQueued(String subject, UUID organizationId, UUID conversationId, String body,
            List<OutgoingAttachment> sent, String clientMessageId) {
        User agent = activeCaller.load(subject);
        Conversation conversation = conversations.findByIdAndOrganizationId(conversationId, organizationId)
                .orElseThrow(ConversationNotFoundException::new);
        Instant now = clock.instant();
        Message saved = messages.saveAndFlush(Message.queuedOutbound(conversation, agent, body, now, clientMessageId));
        List<MessageAttachment> files = saveAttachments(saved, sent);
        conversation.recordMessageAt(now);
        conversation.markRead();
        publisher.publishEvent(new MessageReceivedEvent(organizationId, conversationId, saved.getId(),
                conversation.getChannel(), saved.getDirection(), false));
        publisher.publishEvent(new OutboundMessageQueued(saved.getId(), conversationId));
        return MessageResponse.from(saved, files, now.minus(settings.mirrorMaxAge()));
    }

    /**
     * The reply this sender already stored under the client id, if any. Runs in its own transaction, so after a
     * unique violation it sees the row that won. Another sender's or another conversation's row is never returned:
     * that is a reuse of the id, not a repeat.
     */
    @Transactional(readOnly = true)
    public Optional<MessageResponse> replay(UUID userId, UUID organizationId, UUID conversationId,
            String clientMessageId) {
        return messages.findByOrganizationIdAndClientMessageId(organizationId, clientMessageId).map(existing -> {
            boolean same = existing.getConversation().getId().equals(conversationId)
                    && existing.getSentByUser() != null && existing.getSentByUser().getId().equals(userId);
            if (!same) {
                throw new ClientMessageIdReusedException();
            }
            return MessageResponse.from(existing, List.of(), clock.instant().minus(settings.mirrorMaxAge()));
        });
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
}
