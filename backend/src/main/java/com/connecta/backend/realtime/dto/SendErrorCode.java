package com.connecta.backend.realtime.dto;

/** Why a socket send was refused. Only a problem that can pass by itself is retryable. */
public enum SendErrorCode {
    /** The frame is malformed, or the text is blank or too long. */
    INVALID(false),
    /** Unknown conversation, another organization's, or the caller is not a member (never told apart). */
    NOT_FOUND(false),
    /** The client message id already names another sender's or conversation's reply. */
    CONFLICT(false),
    /** Meta or the channel refuses a reply now (window closed, not connected, token rejected). */
    REFUSED(false),
    /** The account is disabled. */
    FORBIDDEN(false),
    /** The user sent too fast; retry after {@code retryAfterSeconds}. */
    RATE_LIMITED(true),
    /** Anything unexpected on the server; nothing was stored that a retry would duplicate. */
    UNAVAILABLE(true);

    private final boolean retryable;

    SendErrorCode(boolean retryable) {
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
