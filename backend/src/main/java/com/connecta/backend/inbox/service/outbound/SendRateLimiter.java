package com.connecta.backend.inbox.service.outbound;

import com.connecta.backend.config.RealtimeProperties;
import com.connecta.backend.inbox.service.outbound.exception.SendRateLimitedException;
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

@Component
@RequiredArgsConstructor
public class SendRateLimiter {
    private final RealtimeProperties properties;
    private final Clock clock;
    private final ConcurrentMap<UUID, Deque<Instant>> sent = new ConcurrentHashMap<>();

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
