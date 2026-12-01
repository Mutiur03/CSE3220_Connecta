package com.connecta.backend.inbox.domain;

/** Why Meta refused an outbound message: the reply window or a policy, or any other rejection. */
public enum MessageFailureReason {
    WINDOW_CLOSED,
    SEND_FAILED
}
