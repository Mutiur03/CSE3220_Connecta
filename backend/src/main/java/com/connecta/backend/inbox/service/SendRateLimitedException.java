package com.connecta.backend.inbox.service;

import java.time.Duration;

/** A user sent replies faster than allowed. Retryable: {@code retryAfter} says when the oldest send leaves the window. */
public class SendRateLimitedException extends RuntimeException {

    private final transient Duration retryAfter;

    public SendRateLimitedException(Duration retryAfter) {
        super("Too many replies sent, try again shortly");
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
