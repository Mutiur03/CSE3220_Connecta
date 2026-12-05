package com.connecta.backend.realtime.dto;

public enum RealtimeErrorCode {
    INVALID(false),

    NOT_FOUND(false),

    CONFLICT(false),

    REFUSED(false),

    FORBIDDEN(false),

    RATE_LIMITED(true),

    UNAVAILABLE(true);

    private final boolean retryable;

    RealtimeErrorCode(boolean retryable) {
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
