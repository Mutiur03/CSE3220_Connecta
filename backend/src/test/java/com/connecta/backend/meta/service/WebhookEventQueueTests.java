package com.connecta.backend.meta.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.meta.domain.MetaWebhookEvent;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.repository.MetaWebhookEventRepository;
import com.connecta.backend.support.TestClock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class WebhookEventQueueTests {

    private final MetaWebhookEventRepository events = mock(MetaWebhookEventRepository.class);
    private final WebhookEventQueue queue = new WebhookEventQueue(events);

    @Nested
    class Claim {

        @Test
        void everyLockedEventCountsOneMoreAttemptAtThisTime() {
            Instant retryBefore = TestClock.NOW.minusSeconds(60);
            MetaWebhookEvent event = new MetaWebhookEvent(WebhookObject.PAGE, "{}", TestClock.NOW);
            when(events.lockPending(retryBefore, 5)).thenReturn(List.of(event));

            List<MetaWebhookEvent> claimed = queue.claim(TestClock.NOW, retryBefore, 5);

            assertEquals(List.of(event), claimed);
            assertEquals(1, event.getAttempts());
            assertEquals(TestClock.NOW, event.getLastAttemptAt());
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
