package com.connecta.backend.inbox.service;

import com.connecta.backend.config.RealtimeProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Sliding window on how many replies one user may send: {@code sendsPerWindow} within {@code sendRateWindow}
 * (app.realtime.*). It keeps a stray loop in a client from flooding Meta with sends; ordinary typing never reaches
 * it. In memory like the ticket limits, so each backend instance counts its own.
 */
@Component
@RequiredArgsConstructor
public class SendRateLimiter {

    private final RealtimeProperties properties;
    private final Clock clock;
    private final ConcurrentMap<UUID, Deque<Instant>> sent = new ConcurrentHashMap<>();

    /** Counts one send for the user, or throws {@link SendRateLimitedException} when the window is full. */
    public void acquire(UUID userId) {
        Instant now = clock.instant();
        sent.compute(userId, (id, window) -> {
            Deque<Instant> times = window == null ? new ArrayDeque<>() : window;
            drop(times, now);
            if (times.size() >= properties.sendsPerWindow()) {
                Duration wait = Duration.between(now, times.peekFirst().plus(properties.sendRateWindow()));
                throw new SendRateLimitedException(wait.isNegative() ? Duration.ZERO : wait);
            }
            times.addLast(now);
            return times;
        });
    }

    /** Forgets users with nothing in the window, so the map does not grow with every user ever seen. */
    @Scheduled(fixedDelayString = "${app.realtime.sweep-interval:30s}")
    public void sweep() {
        Instant now = clock.instant();
        for (UUID userId : sent.keySet()) {
            sent.computeIfPresent(userId, (id, window) -> {
                drop(window, now);
                return window.isEmpty() ? null : window;
            });
        }
    }

    private void drop(Deque<Instant> times, Instant now) {
        Instant start = now.minus(properties.sendRateWindow());
        while (!times.isEmpty() && !times.peekFirst().isAfter(start)) {
            times.removeFirst();
        }
    }
}
