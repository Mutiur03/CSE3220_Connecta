package com.connecta.backend.meta.service.channel.exception;

import java.time.Duration;
import java.util.Optional;

public class ChannelThrottledException extends ChannelSendFailedException {
    private final Duration retryAfter;

    public ChannelThrottledException(Duration retryAfter, Throwable cause) {
        super("Meta is limiting requests", cause);
        this.retryAfter = retryAfter;
    }

    public Optional<Duration> retryAfter() {
        return Optional.ofNullable(retryAfter);
    }
}
