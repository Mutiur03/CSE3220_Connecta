package com.connecta.backend.inbox.service;

import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.meta.service.StatusReceipt;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies a delivery or read receipt to one organization's conversation with that customer: every outbound
 * message sent up to the receipt's point moves to DELIVERED or READ in one bulk update. The update only moves
 * statuses forward ({@link MessageStatus#advanceableByReceiptTo}), so receipts in any order give the same result
 * and a repeated one changes nothing. Messages that are not SENT or DELIVERED (QUEUED, SENDING, UNCERTAIN, FAILED) are never touched. The conversation is looked up
 * by organization, channel and customer id, so another tenant's rows are never changed; an unknown one is ignored.
 * A real change publishes one {@link MessageStatusChangedEvent}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MessageStatusService {

    /**
     * Our sent_at is taken after Meta answered the send, so it is slightly later than Meta's own timestamp that a
     * watermark is compared with.
     */
    // ponytail: fixed tolerance for send latency; a message sent within it after the watermark may be marked early.
    // Store Meta's timestamp from the echo if that matters.
    static final Duration WATERMARK_TOLERANCE = Duration.ofSeconds(5);

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final ApplicationEventPublisher publisher;

    @Transactional
    public void apply(UUID organizationId, StatusReceipt receipt) {
        conversations.findByOrganizationIdAndChannelAndExternalThreadId(organizationId,
                        IncomingMessageService.channelOf(receipt.channel()), receipt.peerId())
                .ifPresentOrElse(conversation -> advance(organizationId, conversation, receipt),
                        () -> log.debug("Ignoring a receipt for a conversation the organization does not have"));
    }

    private void advance(UUID organizationId, Conversation conversation, StatusReceipt receipt) {
        upTo(organizationId, conversation, receipt).ifPresent(until -> {
            int changed = messages.advanceOutbound(organizationId, conversation.getId(),
                    MessageStatus.advanceableByReceiptTo(receipt.status()), receipt.status(), until);
            if (changed > 0) {
                publisher.publishEvent(MessageStatusChangedEvent.ofReceipt(organizationId, conversation.getId(),
                        receipt.status(), until));
            }
        });
    }

    /** The latest sent_at the receipt covers: the watermark, or when the named message of this thread was sent. */
    private Optional<Instant> upTo(UUID organizationId, Conversation conversation, StatusReceipt receipt) {
        if (receipt.watermark() != null) {
            return Optional.of(receipt.watermark().plus(WATERMARK_TOLERANCE));
        }
        return messages.findByOrganizationIdAndExternalMessageId(organizationId, receipt.externalMessageId())
                .filter(message -> message.getConversation().getId().equals(conversation.getId()))
                .map(Message::getSentAt);
    }
}
