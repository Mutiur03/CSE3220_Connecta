package com.connecta.backend.realtime.dto;

/** Why a socket send or command was refused. Only a problem that can pass by itself is retryable. */
public enum RealtimeErrorCode {
    /** The frame or its arguments are malformed, the command is unknown, or the text is blank or too long. */
    INVALID(false),
    /** Unknown conversation, member or product, another organization's, or the caller is not a member. */
    NOT_FOUND(false),
    /** The client message id already names another sender's or conversation's reply. */
    CONFLICT(false),
    /** A business rule refuses it now: reply window closed, channel not connected, assignee unchanged... */
    REFUSED(false),
    /** The account is disabled, the sign-in session was revoked, or the role does not allow it. */
    FORBIDDEN(false),
    /** The user sent too fast; retry after {@code retryAfterSeconds}. */
    RATE_LIMITED(true),
    /** Anything unexpected on the server; nothing was stored that a retry would duplicate. */
    UNAVAILABLE(true);

    private final boolean retryable;

    RealtimeErrorCode(boolean retryable) {
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
