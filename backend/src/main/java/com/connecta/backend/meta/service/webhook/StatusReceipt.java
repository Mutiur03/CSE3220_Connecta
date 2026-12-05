package com.connecta.backend.meta.service.webhook;

import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.meta.domain.WebhookObject;
import java.time.Instant;

public record StatusReceipt(MessageStatus status, WebhookObject channel, String peerId, Instant watermark,
        String externalMessageId) {
    public static StatusReceipt upTo(MessageStatus status, WebhookObject channel, String peerId, Instant watermark) {
        return new StatusReceipt(status, channel, peerId, watermark, null);
    }

    public static StatusReceipt upToMessage(MessageStatus status, WebhookObject channel, String peerId,
            String externalMessageId) {
        return new StatusReceipt(status, channel, peerId, null, externalMessageId);
    }
}
