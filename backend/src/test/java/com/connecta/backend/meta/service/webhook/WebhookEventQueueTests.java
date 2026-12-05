package com.connecta.backend.meta.service.webhook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.meta.domain.MetaWebhookEvent;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.repository.MetaWebhookEventRepository;
import com.connecta.backend.support.TestClock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class WebhookEventQueueTests {
    private final MetaWebhookEventRepository events = mock(MetaWebhookEventRepository.class);
    private final WebhookEventQueue queue = new WebhookEventQueue(events);

    @Nested
    class Claim {
        private final UUID id = UUID.randomUUID();
        private final Instant retryBefore = TestClock.NOW.minusSeconds(60);

        @Test
        void aFreePendingEventCountsOneMoreAttemptAtThisTime() {
            MetaWebhookEvent event = new MetaWebhookEvent(WebhookObject.PAGE, "{}", TestClock.NOW);
            when(events.lockPendingById(id, retryBefore)).thenReturn(Optional.of(event));

            Optional<MetaWebhookEvent> claimed = queue.claim(id, TestClock.NOW, retryBefore);

            assertEquals(Optional.of(event), claimed);
            assertEquals(1, event.getAttempts());
            assertEquals(TestClock.NOW, event.getLastAttemptAt());
        }

        @Test
        void aDoneGivenUpOrHeldEventIsNotClaimed() {
            when(events.lockPendingById(id, retryBefore)).thenReturn(Optional.empty());

            assertTrue(queue.claim(id, TestClock.NOW, retryBefore).isEmpty());
        }
    }

    @Nested
    class Sweep {
        @Test
        void listsPendingEventsUntouchedSinceTheCutoff() {
            UUID id = UUID.randomUUID();
            Instant cutoff = TestClock.NOW.minusSeconds(60);
            when(events.findStalePendingIds(cutoff, 7)).thenReturn(List.of(id));

            assertEquals(List.of(id), queue.stalePending(cutoff, 7));
        }
    }

    @Nested
    class Purge {
        @Test
        void removesExpiredProcessedAndFailedEventsAndCountsBoth() {
            Instant processedBefore = TestClock.NOW.minusSeconds(100);
            Instant failedBefore = TestClock.NOW.minusSeconds(200);
            when(events.deleteProcessedBefore(processedBefore)).thenReturn(3);
            when(events.deleteFailedBefore(failedBefore)).thenReturn(2);

            assertEquals(5, queue.purge(processedBefore, failedBefore));
        }
    }

    @Nested
    class Finish {
        @Test
        void aProcessedEventIsMarkedProcessed() {
            UUID id = UUID.randomUUID();

            queue.markProcessed(id, TestClock.NOW);

            verify(events).markProcessed(id, TestClock.NOW);
        }

        @Test
        void aFailedEventIsMarkedFailed() {
            UUID id = UUID.randomUUID();

            queue.markFailed(id, TestClock.NOW);

            verify(events).markFailed(id, TestClock.NOW);
        }
    }
}
