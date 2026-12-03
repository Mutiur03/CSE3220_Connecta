package com.connecta.backend.meta.service;

import com.connecta.backend.meta.repository.MetaWebhookEventRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Gauges of the webhook queue: {@code meta.webhook.backlog.size} (pending events) and
 * {@code meta.webhook.backlog.age.seconds} (age of the oldest pending one, 0 when none). Pending means neither
 * processed nor failed, so a given-up event does not keep the age growing (it shows in
 * {@code meta.webhook.processing{result=failed}}). Both read one snapshot that is refreshed at most every
 * {@link #TTL}, so a scrape costs at most two indexed queries per interval, however many scrapers there are.
 */
@Slf4j
@Component
public class WebhookBacklogGauges {

    static final String SIZE = "meta.webhook.backlog.size";
    static final String AGE = "meta.webhook.backlog.age.seconds";
    static final Duration TTL = Duration.ofSeconds(15);

    private final MetaWebhookEventRepository events;
    private final Clock clock;
    private Snapshot snapshot = new Snapshot(Instant.MIN, 0, null);

    public WebhookBacklogGauges(MetaWebhookEventRepository events, Clock clock, MeterRegistry meters) {
        this.events = events;
        this.clock = clock;
        Gauge.builder(SIZE, this, g -> g.snapshot().size())
                .description("Webhook events waiting to be processed").register(meters);
        Gauge.builder(AGE, this, WebhookBacklogGauges::oldestAgeSeconds).baseUnit("seconds")
                .description("Age of the oldest pending webhook event").register(meters);
    }

    private double oldestAgeSeconds() {
        Instant oldest = snapshot().oldest();
        return oldest == null ? 0 : Math.max(0, Duration.between(oldest, clock.instant()).toSeconds());
    }

    private synchronized Snapshot snapshot() {
        Instant now = clock.instant();
        if (Duration.between(snapshot.takenAt(), now).compareTo(TTL) >= 0) {
            try {
                snapshot = new Snapshot(now, events.countPending(), events.oldestPendingReceivedAt());
            } catch (RuntimeException e) {
                log.warn("Webhook backlog gauges could not read the queue: {}", e.getClass().getSimpleName());
                snapshot = new Snapshot(now, snapshot.size(), snapshot.oldest());
            }
        }
        return snapshot;
    }

    private record Snapshot(Instant takenAt, long size, Instant oldest) {
    }
}
