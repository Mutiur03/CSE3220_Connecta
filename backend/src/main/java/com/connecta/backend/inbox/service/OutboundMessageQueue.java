package com.connecta.backend.inbox.service;

import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageAttachmentRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The state of queued replies (Repository over the {@code messages} table, State: forward-only status). The broker
 * only says "reply X is waiting"; the row decides whether X is still to be sent. Every transition is one atomic
 * conditional update in its own short transaction, so no Meta call ever runs inside one and two consumers can
 * never both send the same reply: {@link #claim} turns QUEUED into SENDING for exactly one caller. A real change
 * publishes a {@link MessageStatusChangedEvent}, so open threads reload.
 */
@Service
@RequiredArgsConstructor
public class OutboundMessageQueue {

    /** A QUEUED reply the sweeper may publish again. */
    public record QueuedReply(UUID messageId, UUID conversationId) {
    }

    private final MessageRepository messages;
    private final MessageAttachmentRepository attachments;
    private final ConversationRepository conversations;
    private final ApplicationEventPublisher publisher;

    /** The reply if this caller won the claim (QUEUED, due, nothing earlier unsent), else empty. */
    @Transactional
    public Optional<OutboundJob> claim(UUID messageId, Instant now) {
        if (messages.claimQueued(messageId, now) == 0) {
            return Optional.empty();
        }
        Message message = messages.findById(messageId).orElseThrow();
        UUID organizationId = message.getOrganization().getId();
        Optional<MessageAttachment> file = attachmentsOf(organizationId, messageId).stream().findFirst();
        announce(organizationId, message.getConversation().getId());
        return Optional.of(new OutboundJob(messageId, organizationId, message.getConversation().getId(),
                message.getBody(), message.getAttempts(), file.map(MessageAttachment::getKind).orElse(null),
                file.map(MessageAttachment::getStoredFileId).orElse(null)));
    }

    /** The reply's conversation, loaded for the Meta call (account lookup and reply window). */
    @Transactional(readOnly = true)
    public Conversation conversationOf(OutboundJob job) {
        return conversations.findByIdAndOrganizationId(job.conversationId(), job.organizationId())
                .orElseThrow(ConversationNotFoundException::new);
    }

    /** SENDING to SENT. False when Meta's echo confirmed the reply first. */
    @Transactional
    public boolean markSent(OutboundJob job, String externalMessageId) {
        return changed(job, messages.markSent(job.messageId(), externalMessageId));
    }

    /** SENDING back to QUEUED, due at {@code dueAt}. */
    @Transactional
    public boolean requeue(OutboundJob job, Instant dueAt) {
        return changed(job, messages.requeue(job.messageId(), dueAt));
    }

    /** SENDING to FAILED. The reply's attachment row goes with it (the file is deleted by the caller). */
    @Transactional
    public boolean fail(OutboundJob job, MessageFailureReason reason) {
        boolean failed = changed(job, messages.markFailed(job.messageId(), reason));
        if (failed && job.hasAttachment()) {
            attachments.deleteAll(attachmentsOf(job.organizationId(), job.messageId()));
        }
        return failed;
    }

    /** SENDING to UNCERTAIN: never sent again by the queue. */
    @Transactional
    public boolean markUncertain(OutboundJob job) {
        return changed(job, messages.markUncertain(job.messageId()));
    }

    /** QUEUED replies due before {@code dueBefore}, oldest first, at most {@code limit}. */
    @Transactional(readOnly = true)
    public List<QueuedReply> staleQueued(Instant dueBefore, int limit) {
        return messages.findStaleQueued(dueBefore, Limit.of(limit)).stream()
                .map(message -> new QueuedReply(message.getId(), message.getConversation().getId())).toList();
    }

    /** Marks these replies as just published, so they are left alone for one more interval. */
    @Transactional
    public void touch(Collection<UUID> messageIds, Instant now) {
        if (!messageIds.isEmpty()) {
            messages.touchQueued(messageIds, now);
        }
    }

    /** SENDING replies claimed before {@code claimedBefore} become UNCERTAIN. Returns how many. */
    @Transactional
    public int expireStuck(Instant claimedBefore, int limit) {
        int expired = 0;
        for (Message message : messages.findStuckSending(claimedBefore, Limit.of(limit))) {
            if (messages.markUncertain(message.getId()) > 0) {
                announce(message.getOrganization().getId(), message.getConversation().getId());
                expired++;
            }
        }
        return expired;
    }

    private List<MessageAttachment> attachmentsOf(UUID organizationId, UUID messageId) {
        return attachments.findByMessage(organizationId, List.of(messageId)).getOrDefault(messageId, List.of());
    }

    private boolean changed(OutboundJob job, int rows) {
        if (rows == 0) {
            return false;
        }
        announce(job.organizationId(), job.conversationId());
        return true;
    }

    private void announce(UUID organizationId, UUID conversationId) {
        publisher.publishEvent(new MessageStatusChangedEvent(organizationId, conversationId));
    }
}
