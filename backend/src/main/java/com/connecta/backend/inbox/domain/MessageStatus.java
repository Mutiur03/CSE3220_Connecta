package com.connecta.backend.inbox.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Where an outbound message is on its way to the customer. A reply is {@code QUEUED} (stored, waiting for the
 * outbound queue), then {@code SENDING} (one consumer claimed it), then {@code SENT} (Meta accepted it),
 * {@code DELIVERED} and {@code READ}. A throttled or unreachable attempt goes back from SENDING to QUEUED (the
 * only step back, a retry that is certain not to have reached Meta). {@code FAILED} (refused for good) and
 * {@code READ} are terminal. {@code UNCERTAIN} means the request may have reached Meta: it is never retried, and
 * only Meta's echo (or the sync) can confirm it as SENT. Receipts only move SENT and DELIVERED forward, so they
 * arrive in any order. Inbound messages are always {@code SENT}: the status describes our replies only.
 */
public enum MessageStatus {
    QUEUED,
    SENDING,
    UNCERTAIN,
    SENT,
    DELIVERED,
    READ,
    FAILED;

    /** Whether a message in this status may move to {@code next}. */
    public boolean canMoveTo(MessageStatus next) {
        return switch (this) {
            case QUEUED -> next == SENDING || next == FAILED;
            case SENDING -> next == QUEUED || next == SENT || next == UNCERTAIN || next == FAILED;
            case UNCERTAIN -> next == SENT;
            case SENT -> next == DELIVERED || next == READ;
            case DELIVERED -> next == READ;
            case READ, FAILED -> false;
        };
    }

    /** The statuses a delivery or read receipt moves to {@code target}: those that may move to it. */
    public static Set<MessageStatus> advanceableByReceiptTo(MessageStatus target) {
        Set<MessageStatus> from = EnumSet.noneOf(MessageStatus.class);
        for (MessageStatus status : values()) {
            if (status.canMoveTo(target)) {
                from.add(status);
            }
        }
        return from;
    }
}
