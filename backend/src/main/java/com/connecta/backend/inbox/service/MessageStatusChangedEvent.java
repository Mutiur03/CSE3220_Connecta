package com.connecta.backend.inbox.service;

import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.domain.MessageStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Published (Observer) when the status of outbound messages in a conversation moved, so open threads can show it
 * without reloading. Listeners react after commit. Two shapes: one message ({@link #ofMessage}: the queue moved it)
 * and a receipt ({@link #ofReceipt}: every message sent up to {@code upTo} moved forward, so no single id).
 *
 * @param messageId     the message that moved; null for a receipt
 * @param failureReason why a FAILED message was refused; null otherwise
 * @param upTo          the latest send time a receipt covers; null for one message
 */
public record MessageStatusChangedEvent(UUID organizationId, UUID conversationId, UUID messageId,
        MessageStatus status, MessageFailureReason failureReason, Instant upTo) {

    public static MessageStatusChangedEvent ofMessage(UUID organizationId, UUID conversationId, UUID messageId,
            MessageStatus status, MessageFailureReason failureReason) {
        return new MessageStatusChangedEvent(organizationId, conversationId, messageId, status, failureReason, null);
    }

    public static MessageStatusChangedEvent ofReceipt(UUID organizationId, UUID conversationId,
            MessageStatus status, Instant upTo) {
        return new MessageStatusChangedEvent(organizationId, conversationId, null, status, null, upTo);
    }
}
