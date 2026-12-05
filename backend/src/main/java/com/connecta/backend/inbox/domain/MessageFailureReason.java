package com.connecta.backend.inbox.domain;

public enum MessageFailureReason {
    WINDOW_CLOSED,
    SEND_FAILED,
    TOKEN_INVALID,
    RETRIES_EXHAUSTED
}
