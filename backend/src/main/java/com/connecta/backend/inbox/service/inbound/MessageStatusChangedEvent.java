package com.connecta.backend.inbox.service.inbound;

import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.domain.MessageStatus;
import java.time.Instant;
import java.util.UUID;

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
