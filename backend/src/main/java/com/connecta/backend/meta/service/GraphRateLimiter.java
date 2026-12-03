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

/**
 * The back-off registry of the Meta reads (history import and sync). It tells a throttle from a Graph answer
 * (error code or usage headers), and remembers until when one account, or the whole app, must not be read: the
 * regain time Meta gives, else an exponential wait with full jitter (a random share of base * 2^(n-1), capped), so
 * accounts throttled together do not all come back at the same moment. Sends never consult it: they are not
 * retried, and an agent's reply is never held back by a background read.
 *
 * <p>State is in memory, for this server instance; a restart forgets the back-off, and Meta's next refusal sets it
 * again.
 */
@Slf4j
@Component
public class GraphRateLimiter {

    /** Doubling stops here, so the shift cannot overflow; the cap is reached long before. */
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

    /** The jitter source (a value in [0, 1)) is a parameter so tests are deterministic. */
    GraphRateLimiter(MetaRateLimitProperties properties, Clock clock, DoubleSupplier jitter,
            MessagingMetrics metrics) {
        this.properties = properties;
        this.clock = clock;
        this.jitter = jitter;
        this.metrics = metrics;
    }

    /**
     * The throttle a Graph answer signals, if any: code 4 or app usage at the threshold limits the app; a user,
     * Page, custom or business use case code, a regain time, or account usage at the threshold limits the account.
     *
     * @param headers the response headers (may be null)
     * @param errorCode the Graph error code of a refusal, or null for a successful answer
     */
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

    /** Backs off the account, or the whole app, for the time Meta gave or the next jittered wait. */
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

    /** A read of the account went through: its back-off, and an expired app back-off, start again from the base. */
    synchronized void recordSuccess(UUID accountId) {
        accounts.remove(accountId);
        if (app != null && !active(app)) {
            app = null;
        }
    }

    /** Whether no Meta read should run at all now. */
    boolean appBackedOff() {
        Backoff current = app;
        return current != null && active(current);
    }

    /** Whether this account, or the whole app, must not be read now. */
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

    /** Full jitter: a random share of min(max, base * 2^(attempts-1)). */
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
