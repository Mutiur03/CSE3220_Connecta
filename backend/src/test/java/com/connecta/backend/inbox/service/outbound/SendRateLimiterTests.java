package com.connecta.backend.inbox.service.outbound;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.connecta.backend.config.RealtimeProperties;
import com.connecta.backend.inbox.service.outbound.exception.SendRateLimitedException;
import com.connecta.backend.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SendRateLimiterTests {
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-05T10:00:00Z"));
    private final SendRateLimiter limiter = new SendRateLimiter(new RealtimeProperties(Duration.ofSeconds(30),
            Duration.ofSeconds(90), Duration.ofSeconds(30), 5, Duration.ofSeconds(5), 65536, 5, 20,
            Duration.ofMinutes(1), 8192, 3, Duration.ofMinutes(1)), clock);
    private final UUID user = UUID.randomUUID();

    @Test
    void sendsUpToTheLimitPass() {
        assertDoesNotThrow(() -> {
            limiter.acquire(user);
            limiter.acquire(user);
            limiter.acquire(user);
        });
    }

    @Test
    void theNextSendIsRefusedWithTheWaitUntilTheOldestLeavesTheWindow() {
        limiter.acquire(user);
        clock.advance(Duration.ofSeconds(10));
        limiter.acquire(user);
        limiter.acquire(user);

        SendRateLimitedException refused = assertThrows(SendRateLimitedException.class, () -> limiter.acquire(user));

        assertEquals(Duration.ofSeconds(50), refused.retryAfter());
    }

    @Test
    void aRefusedSendIsNotCounted() {
        limiter.acquire(user);
        limiter.acquire(user);
        limiter.acquire(user);
        assertThrows(SendRateLimitedException.class, () -> limiter.acquire(user));

        clock.advance(Duration.ofSeconds(61));

        assertDoesNotThrow(() -> limiter.acquire(user));
    }

    @Test
    void eachUserHasHisOwnWindow() {
        for (int i = 0; i < 3; i++) {
            limiter.acquire(user);
        }

        assertDoesNotThrow(() -> limiter.acquire(UUID.randomUUID()));
    }

    @Test
    void sweepForgetsUsersWhoseWindowIsEmpty() {
        limiter.acquire(user);
        clock.advance(Duration.ofMinutes(2));

        limiter.sweep();

        for (int i = 0; i < 3; i++) {
            limiter.acquire(user);
        }
    }
}
