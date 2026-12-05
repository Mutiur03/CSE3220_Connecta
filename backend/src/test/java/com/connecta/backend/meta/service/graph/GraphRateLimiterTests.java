package com.connecta.backend.meta.service.graph;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.connecta.backend.config.MetaRateLimitProperties;
import com.connecta.backend.meta.service.graph.exception.GraphThrottledException.Scope;
import com.connecta.backend.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import com.connecta.backend.meta.service.graph.exception.GraphThrottledException;
import com.connecta.backend.meta.service.webhook.MessagingMetrics;

class GraphRateLimiterTests {
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    private static final MetaRateLimitProperties PROPERTIES =
            new MetaRateLimitProperties(80, Duration.ofMinutes(1), Duration.ofMinutes(10));

    private final MutableClock clock = new MutableClock(NOW);
    private final UUID account = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final GraphRateLimiter limiter =
            new GraphRateLimiter(PROPERTIES, clock, () -> 0.5, new MessagingMetrics(meters));

    private static HttpHeaders headers(String name, String value) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(name, value);
        return headers;
    }

    private static GraphThrottledException throttle(Scope scope, Duration retryAfter) {
        return new GraphThrottledException(scope, retryAfter);
    }

    @Nested
    class Detection {
        @Test
        void codeFourIsAnAppThrottle() {
            assertEquals(Scope.APP, limiter.throttleOf(null, 4).orElseThrow().scope());
        }

        @Test
        void userPageCustomAndBusinessUseCaseCodesAreAccountThrottles() {
            for (int code : new int[] {17, 32, 613, 80000, 80001, 80002, 80006, 80014}) {
                assertEquals(Scope.ACCOUNT, limiter.throttleOf(null, code).orElseThrow().scope(), "code " + code);
            }
        }

        @Test
        void otherCodesAndQuietHeadersAreNoThrottle() {
            assertEquals(Optional.empty(), limiter.throttleOf(null, 100));
            assertEquals(Optional.empty(), limiter.throttleOf(null, 80015));
            assertEquals(Optional.empty(), limiter.throttleOf(
                    headers("X-App-Usage", "{\"call_count\":79,\"total_time\":10,\"total_cputime\":3}"), null));
        }

        @Test
        void appUsageAtTheThresholdInAnyFigureThrottlesTheApp() {
            Optional<GraphThrottledException> throttle = limiter.throttleOf(
                    headers("X-App-Usage", "{\"call_count\":10,\"total_time\":80,\"total_cputime\":3}"), null);

            assertEquals(Scope.APP, throttle.orElseThrow().scope());
        }

        @Test
        void theBusinessUseCaseRegainTimeIsReadInMinutes() {
            HttpHeaders buc = headers("X-Business-Use-Case-Usage", "{\"1\":[{\"type\":\"pages\",\"call_count\":20,"
                    + "\"estimated_time_to_regain_access\":0}],\"2\":[{\"type\":\"messenger\",\"call_count\":100,"
                    + "\"estimated_time_to_regain_access\":15}]}");

            GraphThrottledException throttle = limiter.throttleOf(buc, null).orElseThrow();

            assertEquals(Scope.ACCOUNT, throttle.scope());
            assertEquals(Optional.of(Duration.ofMinutes(15)), throttle.retryAfter());
        }

        @Test
        void businessUseCaseUsageAtTheThresholdThrottlesTheAccountWithoutARegainTime() {
            HttpHeaders buc = headers("X-Business-Use-Case-Usage",
                    "{\"1\":[{\"type\":\"instagram\",\"call_count\":85,\"estimated_time_to_regain_access\":0}]}");

            GraphThrottledException throttle = limiter.throttleOf(buc, null).orElseThrow();

            assertEquals(Scope.ACCOUNT, throttle.scope());
            assertTrue(throttle.retryAfter().isEmpty());
        }

        @Test
        void anUnreadableHeaderIsNoUsage() {
            assertEquals(Optional.empty(), limiter.throttleOf(headers("X-App-Usage", "not json"), null));
            assertEquals(Optional.empty(), limiter.throttleOf(headers("X-Business-Use-Case-Usage", "[1]"), null));
        }
    }

    @Nested
    class Backoff {
        @Test
        void aRegainTimeBacksTheAccountOffForExactlyThatLong() {
            limiter.record(account, throttle(Scope.ACCOUNT, Duration.ofMinutes(15)));

            clock.advance(Duration.ofMinutes(15).minusSeconds(1));
            assertTrue(limiter.backedOff(account));
            assertFalse(limiter.backedOff(other));
            clock.advance(Duration.ofSeconds(1));
            assertFalse(limiter.backedOff(account));
        }

        @Test
        void withoutARegainTimeTheWaitDoublesWithJitterUpToTheCap() {
            assertEquals(Duration.ofSeconds(30), limiter.jittered(1));
            assertEquals(Duration.ofMinutes(1), limiter.jittered(2));
            assertEquals(Duration.ofMinutes(2), limiter.jittered(3));
            assertEquals(Duration.ofMinutes(5), limiter.jittered(5));
            assertEquals(Duration.ofMinutes(5), limiter.jittered(1000));
        }

        @Test
        void fullJitterSpansZeroToTheCeiling() {
            GraphRateLimiter none = new GraphRateLimiter(PROPERTIES, clock, () -> 0.0, new MessagingMetrics(new SimpleMeterRegistry()));
            GraphRateLimiter most = new GraphRateLimiter(PROPERTIES, clock, () -> 0.75, new MessagingMetrics(new SimpleMeterRegistry()));

            assertEquals(Duration.ZERO, none.jittered(4));
            assertEquals(Duration.ofMinutes(6), most.jittered(4));
        }

        @Test
        void throttlesInARowGrowTheWaitAndASuccessResetsIt() {
            limiter.record(account, throttle(Scope.ACCOUNT, null));
            clock.advance(Duration.ofSeconds(30));
            assertFalse(limiter.backedOff(account));

            limiter.record(account, throttle(Scope.ACCOUNT, null));
            clock.advance(Duration.ofSeconds(59));
            assertTrue(limiter.backedOff(account), "the second wait is twice the first");
            clock.advance(Duration.ofSeconds(1));

            limiter.recordSuccess(account);
            limiter.record(account, throttle(Scope.ACCOUNT, null));
            clock.advance(Duration.ofSeconds(30));
            assertFalse(limiter.backedOff(account), "after a success the wait starts from the base again");
        }

        @Test
        void anAppThrottleBacksOffEveryAccountUntilItExpires() {
            limiter.record(account, throttle(Scope.APP, null));

            assertTrue(limiter.appBackedOff());
            assertTrue(limiter.backedOff(other));
            clock.advance(Duration.ofSeconds(30));
            assertFalse(limiter.appBackedOff());
            assertFalse(limiter.backedOff(other));
        }
    }

    @Test
    void everyBackOffIsCountedByScopeOnly() {
        limiter.record(account, throttle(Scope.ACCOUNT, null));
        limiter.record(other, throttle(Scope.ACCOUNT, null));
        limiter.record(account, throttle(Scope.APP, null));

        assertEquals(2, MeterCounts.of(meters, "meta.graph.backoff", "scope", "account"));
        assertEquals(1, MeterCounts.of(meters, "meta.graph.backoff", "scope", "app"));
    }
}
