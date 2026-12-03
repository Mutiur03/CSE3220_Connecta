package com.connecta.backend.inbox.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Where an outbound message is on its way to the customer, in order: {@code PENDING} (sent, Meta did not confirm),
 * {@code SENT} (Meta accepted it), {@code DELIVERED}, {@code READ}. {@code FAILED} (Meta refused it) is terminal.
 * A status only moves forward, so receipts arriving out of order never undo a later state. Inbound messages are
 * always {@code SENT}: the status describes our replies only.
 */
public enum MessageStatus {
    PENDING,
    SENT,
    DELIVERED,
    READ,
    FAILED;

    /** Whether a message in this status may move to {@code next}. Only an unconfirmed send can fail. */
    public boolean canMoveTo(MessageStatus next) {
        if (this == FAILED || next == PENDING) {
            return false;
        }
        if (next == FAILED) {
            return this == PENDING;
        }
        return next.ordinal() > ordinal();
    }

    /**
     * The statuses a delivery or read receipt moves to {@code target}: those Meta accepted and that are behind it.
     * A PENDING message has no Meta id yet, so a receipt never confirms it.
     */
    public static Set<MessageStatus> advanceableByReceiptTo(MessageStatus target) {
        Set<MessageStatus> from = EnumSet.noneOf(MessageStatus.class);
        for (MessageStatus status : values()) {
            if (status != PENDING && status.canMoveTo(target)) {
                from.add(status);
            }
        }
        return from;
    }
}
