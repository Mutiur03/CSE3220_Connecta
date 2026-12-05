package com.connecta.backend.inbox.service.outbound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.inbox.service.outbound.OutboundMessageQueue.Backlog;
import com.connecta.backend.support.MutableClock;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class OutboundBacklogGaugesTests {
    private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

    private final OutboundMessageQueue queue = mock(OutboundMessageQueue.class);
    private final MutableClock clock = new MutableClock(NOW);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private double size(String status) {
        return meters.get(OutboundBacklogGauges.SIZE).tag(OutboundBacklogGauges.STATUS_TAG, status).gauge().value();
    }

    private double age() {
        return meters.get(OutboundBacklogGauges.AGE).gauge().value();
    }

    @Nested
    class Values {
        @Test
        void reportsQueuedAndSendingSeparatelyAndTheAgeOfTheOldestQueuedReply() {
            when(queue.backlog()).thenReturn(new Backlog(5, 2, NOW.minusSeconds(120)));
            new OutboundBacklogGauges(queue, clock, meters);

            assertEquals(5, size("queued"));
            assertEquals(2, size("sending"));
            assertEquals(120, age());
        }

        @Test
        void reportsTheRepliesWaitingForARetry() {
            when(queue.backlog()).thenReturn(new Backlog(5, 0, NOW.minusSeconds(5), 3));
            new OutboundBacklogGauges(queue, clock, meters);

            assertEquals(3, size("retry_waiting"));
        }

        @Test
        void anEmptyQueueIsZeroEverywhere() {
            when(queue.backlog()).thenReturn(new Backlog(0, 0, null));
            new OutboundBacklogGauges(queue, clock, meters);

            assertEquals(0, size("queued"));
            assertEquals(0, size("sending"));
            assertEquals(0, age());
        }

        @Test
        void aReplyWrittenInTheFutureIsNeverANegativeAge() {
            when(queue.backlog()).thenReturn(new Backlog(1, 0, NOW.plusSeconds(30)));
            new OutboundBacklogGauges(queue, clock, meters);

            assertEquals(0, age());
        }
    }

    @Nested
    class Snapshot {
        @Test
        void scrapesInsideTheTtlShareOneReadAndALaterScrapeReadsAgain() {
            when(queue.backlog()).thenReturn(new Backlog(1, 0, NOW.minusSeconds(10)));
            new OutboundBacklogGauges(queue, clock, meters);

            size("queued");
            size("sending");
            age();
            clock.advance(Duration.ofSeconds(5));
            size("queued");
            verify(queue, times(1)).backlog();

            clock.advance(OutboundBacklogGauges.TTL);
            assertEquals(1, size("queued"));
            verify(queue, times(2)).backlog();
            assertEquals(30, age());
        }

        @Test
        void aFailedReadKeepsTheLastSnapshotAndWaitsForTheNextTtl() {
            when(queue.backlog()).thenReturn(new Backlog(4, 1, null)).thenThrow(new IllegalStateException("db"));
            new OutboundBacklogGauges(queue, clock, meters);
            size("queued");

            clock.advance(OutboundBacklogGauges.TTL);

            assertEquals(4, size("queued"));
            assertEquals(1, size("sending"));
            verify(queue, times(2)).backlog();
        }
    }
}
