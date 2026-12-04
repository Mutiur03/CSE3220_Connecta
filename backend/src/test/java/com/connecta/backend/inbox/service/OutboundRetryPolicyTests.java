package com.connecta.backend.inbox.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.connecta.backend.config.OutboundQueueProperties;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class OutboundRetryPolicyTests {

    private static final OutboundQueueProperties DEFAULTS = OutboundQueueProperties.defaults();

    /** nextDouble() of 0.5: the middle of the jitter range, so no jitter at all. */
    private static final RandomGenerator MIDDLE = () -> Long.MIN_VALUE;
    /** nextDouble() of 0: the bottom of the jitter range. */
    private static final RandomGenerator LOWEST = () -> 0L;
    /** nextDouble() just under 1: the top of the jitter range. */
    private static final RandomGenerator HIGHEST = () -> -1L;

    private final OutboundRetryPolicy policy = new OutboundRetryPolicy(DEFAULTS, MIDDLE);

    @Nested
    class Unreachable {

        @Test
        void followsOneTwoFourEightSixteenThirtyThenSixtySeconds() {
            List<Long> seconds = java.util.stream.IntStream.rangeClosed(1, 9)
                    .mapToObj(attempt -> policy.afterUnreachable(attempt).orElseThrow().toSeconds()).toList();

            assertEquals(List.of(1L, 2L, 4L, 8L, 16L, 30L, 60L, 60L, 60L), seconds);
        }

        @Test
        void triesForAboutFourMinutesInAllBeforeGivingUp() {
            long total = java.util.stream.IntStream.range(1, DEFAULTS.connectMaxAttempts())
                    .mapToLong(attempt -> policy.afterUnreachable(attempt).orElseThrow().toSeconds()).sum();

            assertEquals(241, total);
            assertEquals(Optional.empty(), policy.afterUnreachable(DEFAULTS.connectMaxAttempts()));
        }

        @Test
        void jitterSpreadsAWaitByTheConfiguredFractionAroundTheScheduledValue() {
            Duration base = Duration.ofSeconds(16);
            double spread = DEFAULTS.connectJitter();

            Duration lowest = new OutboundRetryPolicy(DEFAULTS, LOWEST).afterUnreachable(5).orElseThrow();
            Duration highest = new OutboundRetryPolicy(DEFAULTS, HIGHEST).afterUnreachable(5).orElseThrow();

            assertEquals(Math.round(base.toMillis() * (1 - spread)), lowest.toMillis());
            assertTrue(highest.toMillis() <= Math.round(base.toMillis() * (1 + spread)));
            assertTrue(highest.toMillis() > base.toMillis());
        }

        @Test
        void aShorterConfiguredScheduleRepeatsItsLastValue() {
            OutboundQueueProperties custom = new OutboundQueueProperties(0, 0, null, null, null, 0,
                    List.of(Duration.ofMillis(100), Duration.ofMillis(200)), 0.2, 6);
            OutboundRetryPolicy shorter = new OutboundRetryPolicy(custom, MIDDLE);

            assertEquals(Duration.ofMillis(100), shorter.afterUnreachable(1).orElseThrow());
            assertEquals(Duration.ofMillis(200), shorter.afterUnreachable(2).orElseThrow());
            assertEquals(Duration.ofMillis(200), shorter.afterUnreachable(5).orElseThrow());
            assertEquals(Optional.empty(), shorter.afterUnreachable(6));
        }
    }

    @Nested
    class Throttle {

        @Test
        void waitsWhatMetaSaysWhenItSaysSo() {
            assertEquals(Optional.of(Duration.ofMinutes(3)),
                    policy.afterThrottle(1, Optional.of(Duration.ofMinutes(3))));
        }

        @Test
        void otherwiseBacksOffLongerWithEveryAttempt() {
            assertEquals(Optional.of(DEFAULTS.retryBackoff()), policy.afterThrottle(1, Optional.empty()));
            assertEquals(Optional.of(DEFAULTS.retryBackoff().multipliedBy(3)),
                    policy.afterThrottle(3, Optional.empty()));
        }

        @Test
        void givesUpAtItsOwnAttemptLimit() {
            assertEquals(Optional.empty(), policy.afterThrottle(DEFAULTS.maxAttempts(), Optional.empty()));
            assertEquals(Optional.empty(),
                    policy.afterThrottle(DEFAULTS.maxAttempts(), Optional.of(Duration.ofSeconds(1))));
        }

        @Test
        void isNotAffectedByTheConnectSchedule() {
            assertTrue(DEFAULTS.connectMaxAttempts() > DEFAULTS.maxAttempts());
            assertEquals(Optional.empty(), policy.afterThrottle(DEFAULTS.maxAttempts(), Optional.empty()));
        }
    }

    @Nested
    class Settings {

        @Test
        void aBadConnectSettingFallsBackToTheDefaultsInsteadOfDisablingRetries() {
            OutboundQueueProperties bad = new OutboundQueueProperties(0, 0, null, null, null, 0,
                    List.of(Duration.ZERO), 7, -1);

            assertEquals(DEFAULTS.connectBackoff(), bad.connectBackoff());
            assertEquals(DEFAULTS.connectJitter(), bad.connectJitter());
            assertEquals(DEFAULTS.connectMaxAttempts(), bad.connectMaxAttempts());
            assertEquals(10, DEFAULTS.connectMaxAttempts());
        }
    }
}
