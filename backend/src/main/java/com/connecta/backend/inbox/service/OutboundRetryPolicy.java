package com.connecta.backend.inbox.service;

import com.connecta.backend.config.OutboundQueueProperties;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.random.RandomGenerator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * How long a reply waits before its next Meta call, and when it has had enough tries (Strategy: one schedule per
 * kind of failure). A throttle waits what Meta says, else the retry backoff times the attempt number, up to
 * {@code max-attempts}. A failed connection follows its own, shorter schedule with jitter, up to
 * {@code connect-max-attempts}: nothing reached Meta, and a network blip is usually over within seconds. Empty means
 * no more tries.
 */
@Component
public class OutboundRetryPolicy {

    private final OutboundQueueProperties properties;
    private final RandomGenerator random;

    @Autowired
    public OutboundRetryPolicy(OutboundQueueProperties properties) {
        this(properties, RandomGenerator.getDefault());
    }

    /** The generator is a parameter so a test can fix the jitter. */
    OutboundRetryPolicy(OutboundQueueProperties properties, RandomGenerator random) {
        this.properties = properties;
        this.random = random;
    }

    /** The wait after attempt number {@code attempt} (1 for the first) failed with a throttle. */
    public Optional<Duration> afterThrottle(int attempt, Optional<Duration> retryAfter) {
        if (attempt >= properties.maxAttempts()) {
            return Optional.empty();
        }
        return Optional.of(retryAfter.orElseGet(() -> properties.retryBackoff().multipliedBy(attempt)));
    }

    /** The wait after attempt number {@code attempt} (1 for the first) failed to open a connection. */
    public Optional<Duration> afterUnreachable(int attempt) {
        if (attempt >= properties.connectMaxAttempts()) {
            return Optional.empty();
        }
        List<Duration> schedule = properties.connectBackoff();
        Duration base = schedule.get(Math.min(attempt, schedule.size()) - 1);
        double spread = properties.connectJitter() * (2 * random.nextDouble() - 1);
        return Optional.of(Duration.ofMillis(Math.round(base.toMillis() * (1 + spread))));
    }
}
