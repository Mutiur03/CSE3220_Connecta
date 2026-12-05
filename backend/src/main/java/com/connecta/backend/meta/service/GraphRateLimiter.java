package com.connecta.backend.meta.service;

import com.connecta.backend.config.MetaRateLimitProperties;
import com.connecta.backend.meta.service.GraphThrottledException.Scope;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class GraphRateLimiter {
    private static final int MAX_DOUBLINGS = 20;

    private final MetaRateLimitProperties properties;
    private final Clock clock;
    private final DoubleSupplier jitter;
    private final MessagingMetrics metrics;
    private final Map<UUID, Backoff> accounts = new ConcurrentHashMap<>();
    private volatile Backoff app;

    @Autowired
    public GraphRateLimiter(MetaRateLimitProperties properties, Clock clock, MessagingMetrics metrics) {
        this(properties, clock, () -> ThreadLocalRandom.current().nextDouble(), metrics);
    }

    GraphRateLimiter(MetaRateLimitProperties properties, Clock clock, DoubleSupplier jitter,
            MessagingMetrics metrics) {
        this.properties = properties;
        this.clock = clock;
        this.jitter = jitter;
        this.metrics = metrics;
    }

    Optional<GraphThrottledException> throttleOf(HttpHeaders headers, Integer errorCode) {
        Duration regain = GraphUsage.regainTime(headers);
        if (GraphErrors.appThrottled(errorCode)) {
            return Optional.of(new GraphThrottledException(Scope.APP, null));
        }
        if (GraphErrors.accountThrottled(errorCode)) {
            return Optional.of(new GraphThrottledException(Scope.ACCOUNT, regain));
        }
        if (GraphUsage.appPercent(headers) >= properties.appUsageThreshold()) {
            return Optional.of(new GraphThrottledException(Scope.APP, null));
        }
        if (regain != null || GraphUsage.accountPercent(headers) >= properties.appUsageThreshold()) {
            return Optional.of(new GraphThrottledException(Scope.ACCOUNT, regain));
        }
        return Optional.empty();
    }

    synchronized void record(UUID accountId, GraphThrottledException throttle) {
        metrics.backoff(throttle.scope());
        if (throttle.scope() == Scope.APP) {
            app = next(app, throttle);
            log.warn("Meta app throttled; reads paused until {}", app.until());
        } else {
            Backoff backoff = next(accounts.get(accountId), throttle);
            accounts.put(accountId, backoff);
            log.warn("Meta throttled account {}; its reads paused until {}", accountId, backoff.until());
        }
    }

    synchronized void recordSuccess(UUID accountId) {
        accounts.remove(accountId);
        if (app != null && !active(app)) {
            app = null;
        }
    }

    boolean appBackedOff() {
        Backoff current = app;
        return current != null && active(current);
    }

    boolean backedOff(UUID accountId) {
        Backoff backoff = accounts.get(accountId);
        return appBackedOff() || backoff != null && active(backoff);
    }

    private boolean active(Backoff backoff) {
        return clock.instant().isBefore(backoff.until());
    }

    private Backoff next(Backoff previous, GraphThrottledException throttle) {
        int attempts = previous == null ? 1 : previous.attempts() + 1;
        Duration wait = throttle.retryAfter().orElseGet(() -> jittered(attempts));
        return new Backoff(clock.instant().plus(wait), attempts);
    }

    Duration jittered(int attempts) {
        Duration ceiling = properties.baseBackoff().multipliedBy(1L << Math.min(attempts - 1, MAX_DOUBLINGS));
        if (ceiling.compareTo(properties.maxBackoff()) > 0) {
            ceiling = properties.maxBackoff();
        }
        return Duration.ofMillis((long) (ceiling.toMillis() * jitter.getAsDouble()));
    }

    private record Backoff(Instant until, int attempts) {
    }
}
