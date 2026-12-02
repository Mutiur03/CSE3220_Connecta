package com.connecta.backend.meta.service;

import java.time.Duration;
import java.util.Optional;

/**
 * Meta refused a send because a rate limit was reached. The message was not delivered and is never resent
 * automatically; the agent may send it again once the limit has passed.
 */
public class ChannelThrottledException extends ChannelSendFailedException {

    private final Duration retryAfter;

    public ChannelThrottledException(Duration retryAfter, Throwable cause) {
        super("Meta is limiting requests", cause);
        this.retryAfter = retryAfter;
    }

    /** How long Meta says the limit lasts, when it says so. */
    public Optional<Duration> retryAfter() {
        return Optional.ofNullable(retryAfter);
    }
}
