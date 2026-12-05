package com.connecta.backend.meta.service.webhook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.meta.repository.MetaWebhookEventRepository;
import com.connecta.backend.support.MutableClock;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class WebhookBacklogGaugesTests {
    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");

    private final MetaWebhookEventRepository events = mock(MetaWebhookEventRepository.class);
    private final MutableClock clock = new MutableClock(NOW);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private double gauge(String name) {
        return meters.get(name).gauge().value();
    }

    @Test
    void reportsThePendingCountAndTheAgeOfTheOldestPendingEvent() {
        when(events.countPending()).thenReturn(7L);
        when(events.oldestPendingReceivedAt()).thenReturn(NOW.minusSeconds(90));
        new WebhookBacklogGauges(events, clock, meters);

        assertEquals(7, gauge("meta.webhook.backlog.size"));
        assertEquals(90, gauge("meta.webhook.backlog.age.seconds"));
    }

    @Test
    void anEmptyQueueIsAgeZero() {
        when(events.countPending()).thenReturn(0L);
        when(events.oldestPendingReceivedAt()).thenReturn(null);
        new WebhookBacklogGauges(events, clock, meters);

        assertEquals(0, gauge("meta.webhook.backlog.size"));
        assertEquals(0, gauge("meta.webhook.backlog.age.seconds"));
    }

    @Test
    void scrapesInsideTheTtlShareOneReadAndALaterScrapeReadsAgain() {
        when(events.countPending()).thenReturn(1L);
        when(events.oldestPendingReceivedAt()).thenReturn(NOW.minusSeconds(10));
        new WebhookBacklogGauges(events, clock, meters);

        gauge("meta.webhook.backlog.size");
        gauge("meta.webhook.backlog.age.seconds");
        clock.advance(Duration.ofSeconds(5));
        gauge("meta.webhook.backlog.size");
        verify(events, times(1)).countPending();

        clock.advance(WebhookBacklogGauges.TTL);
        assertEquals(1, gauge("meta.webhook.backlog.size"));
        verify(events, times(2)).countPending();
        assertEquals(30, gauge("meta.webhook.backlog.age.seconds"));
    }

    @Test
    void aFailedReadKeepsTheLastSnapshot() {
        when(events.countPending()).thenReturn(4L).thenThrow(new IllegalStateException("db"));
        when(events.oldestPendingReceivedAt()).thenReturn(NOW.minusSeconds(10));
        new WebhookBacklogGauges(events, clock, meters);
        gauge("meta.webhook.backlog.size");

        clock.advance(WebhookBacklogGauges.TTL);

        assertEquals(4, gauge("meta.webhook.backlog.size"));
    }
}
