package com.connecta.backend.inbox.service.outbound;

import com.connecta.backend.config.OutboundQueueProperties;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.random.RandomGenerator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class OutboundRetryPolicy {
    private final OutboundQueueProperties properties;
    private final RandomGenerator random;

    @Autowired
    public OutboundRetryPolicy(OutboundQueueProperties properties) {
        this(properties, new Random());
    }

    OutboundRetryPolicy(OutboundQueueProperties properties, RandomGenerator random) {
        this.properties = properties;
        this.random = random;
    }

    public Optional<Duration> afterThrottle(int attempt, Optional<Duration> retryAfter) {
        if (attempt >= properties.maxAttempts()) {
            return Optional.empty();
        }
        return Optional.of(retryAfter.orElseGet(() -> properties.retryBackoff().multipliedBy(attempt)));
    }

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
