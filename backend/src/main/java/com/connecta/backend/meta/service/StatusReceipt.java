package com.connecta.backend.meta.service;

import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.meta.domain.WebhookObject;
import java.time.Instant;

/**
 * A delivery or read receipt from a customer: every message we sent them up to a point reached that status. The
 * point is a watermark time (Messenger {@code delivery} and {@code read}) or the id of the last message seen
 * (Instagram {@code read}); exactly one of the two is set.
 *
 * @param status DELIVERED or READ
 * @param channel the product the receipt came through
 * @param peerId the customer's id (the conversation's thread id)
 * @param watermark every message sent at or before it has the status; null when {@code externalMessageId} is set
 * @param externalMessageId Meta's id of the last message seen; null when {@code watermark} is set
 */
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
