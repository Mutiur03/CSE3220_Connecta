package com.connecta.backend.meta.service.webhook;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.common.service.InMemoryLocks;
import com.connecta.backend.config.MetaWebhookWorkerProperties;
import com.connecta.backend.support.TestClock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class WebhookEventSweeperTests {
    private static final MetaWebhookWorkerProperties PROPERTIES = MetaWebhookWorkerProperties.defaults();

    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private final InMemoryLocks locks = new InMemoryLocks();
    private WebhookEventQueue queue;
    private WebhookEventPublisher publisher;
    private WebhookEventSweeper sweeper;

    @BeforeEach
    void setUp() {
        queue = mock(WebhookEventQueue.class);
        publisher = mock(WebhookEventPublisher.class);
        sweeper = new WebhookEventSweeper(queue, publisher, PROPERTIES, locks, TestClock.FIXED);
    }

    @Nested
    class Republishing {
        @Test
        void looksForPendingEventsUntouchedForTheBackoffUpToOneBatch() {
            sweeper.republishStale();

            verify(queue).stalePending(TestClock.NOW.minus(PROPERTIES.retryBackoff()), PROPERTIES.batchSize());
        }

        @Test
        void publishesEveryStaleEventAgainAndCountsThem() {
            when(queue.stalePending(any(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of(first, second));
            when(publisher.publish(any())).thenReturn(true);

            assertEquals(2, sweeper.republishStale());

            verify(publisher).publish(first);
            verify(publisher).publish(second);
        }

        @Test
        void stopsAtTheFirstPublishTheBrokerRefuses() {
            when(queue.stalePending(any(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of(first, second));
            when(publisher.publish(first)).thenReturn(false);

            assertEquals(0, sweeper.republishStale());

            verify(publisher, never()).publish(second);
        }

        @Test
        void nothingStaleMeansNothingPublished() {
            assertEquals(0, sweeper.republishStale());

            verify(publisher, never()).publish(any());
        }
    }

    @Nested
    class Scheduling {
        @Test
        void aRunOnAnotherInstanceHoldingTheLockPublishesNothing() {
            locks.holdElsewhere(WebhookEventSweeper.LOCK);
            when(queue.stalePending(any(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of(first));

            sweeper.run();

            verify(publisher, never()).publish(any());
        }

        @Test
        void theLockIsFreeAgainAfterARun() {
            sweeper.run();

            assertEquals(false, locks.isHeld(WebhookEventSweeper.LOCK));
        }

        @Test
        void aDatabaseFailureDoesNotStopTheSchedule() {
            when(queue.stalePending(any(), org.mockito.ArgumentMatchers.anyInt()))
                    .thenThrow(new IllegalStateException("database down"));

            assertDoesNotThrow(() -> sweeper.run());
        }
    }
}
