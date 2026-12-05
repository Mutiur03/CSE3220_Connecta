package com.connecta.backend.inbox.domain;

import java.util.EnumSet;
import java.util.Set;

public enum MessageStatus {
    QUEUED,
    SENDING,
    UNCERTAIN,
    SENT,
    DELIVERED,
    READ,
    FAILED;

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
