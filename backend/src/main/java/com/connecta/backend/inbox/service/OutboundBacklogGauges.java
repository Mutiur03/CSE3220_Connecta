package com.connecta.backend.inbox.service;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Gauges of the outbound send queue: {@code meta.outbound.backlog.size{status=queued|sending|retry_waiting}}
 * (retry_waiting is part of queued: the replies waiting for a retry, so a held-up conversation is told apart from
 * a long queue) and
 * {@code meta.outbound.backlog.age.seconds} (age of the oldest QUEUED reply, 0 when none). Age counts from when the
 * reply was written ({@code sent_at}), not from its due time: the sweeper rewrites the due time every time it
 * republishes, so only {@code sent_at} says how long the reply has really been waiting, backoff included.
 * Everything reads one snapshot refreshed at most every {@link #TTL}, so scraping costs no more queries per
 * interval however many scrapers there are (same approach as {@code WebhookBacklogGauges}).
 */
@Slf4j
@Component
public class OutboundBacklogGauges {

    static final String SIZE = "meta.outbound.backlog.size";
    static final String AGE = "meta.outbound.backlog.age.seconds";
    static final String STATUS_TAG = "status";
    static final String QUEUED = "queued";
    static final String SENDING = "sending";
    static final String RETRY_WAITING = "retry_waiting";
    static final Duration TTL = Duration.ofSeconds(15);

    private final OutboundMessageQueue queue;
    private final Clock clock;
    private OutboundMessageQueue.Backlog snapshot = new OutboundMessageQueue.Backlog(0, 0, null, 0);
    private Instant takenAt = Instant.MIN;

    public OutboundBacklogGauges(OutboundMessageQueue queue, Clock clock, MeterRegistry meters) {
        this.queue = queue;
        this.clock = clock;
        Gauge.builder(SIZE, this, g -> g.snapshot().queued()).tag(STATUS_TAG, QUEUED)
                .description("Replies waiting to be sent").register(meters);
        Gauge.builder(SIZE, this, g -> g.snapshot().sending()).tag(STATUS_TAG, SENDING)
                .description("Replies claimed by a consumer and being sent").register(meters);
        Gauge.builder(SIZE, this, g -> g.snapshot().retryWaiting()).tag(STATUS_TAG, RETRY_WAITING)
                .description("QUEUED replies not due yet: waiting for a retry, which holds back the replies behind them")
                .register(meters);
        Gauge.builder(AGE, this, OutboundBacklogGauges::oldestAgeSeconds).baseUnit("seconds")
                .description("Age of the oldest QUEUED reply").register(meters);
    }

    private double oldestAgeSeconds() {
        Instant oldest = snapshot().oldestQueuedSentAt();
        return oldest == null ? 0 : Math.max(0, Duration.between(oldest, clock.instant()).toSeconds());
    }

    private synchronized OutboundMessageQueue.Backlog snapshot() {
        Instant now = clock.instant();
        if (Duration.between(takenAt, now).compareTo(TTL) >= 0) {
            try {
                snapshot = queue.backlog();
            } catch (RuntimeException e) {
                log.warn("Outbound backlog gauges could not read the queue: {}", e.getClass().getSimpleName());
            }
            takenAt = now;
        }
        return snapshot;
    }
}
