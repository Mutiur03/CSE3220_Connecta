package com.connecta.backend.inbox.service.outbound.exception;

import java.time.Duration;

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
