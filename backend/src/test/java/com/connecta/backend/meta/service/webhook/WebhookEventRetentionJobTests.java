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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class WebhookEventRetentionJobTests {
    private static final MetaWebhookWorkerProperties PROPERTIES = MetaWebhookWorkerProperties.defaults();

    private final InMemoryLocks locks = new InMemoryLocks();
    private WebhookEventQueue queue;
    private WebhookEventRetentionJob job;

    @BeforeEach
    void setUp() {
        queue = mock(WebhookEventQueue.class);
        job = new WebhookEventRetentionJob(queue, PROPERTIES, locks, TestClock.FIXED);
    }

    @Nested
    class Purging {
        @Test
        void deletesProcessedEventsAfterTheirRetentionAndFailedOnesAfterTheirs() {
            when(queue.purge(any(), any())).thenReturn(4);

            assertEquals(4, job.purge());

            verify(queue).purge(TestClock.NOW.minus(PROPERTIES.processedRetention()),
                    TestClock.NOW.minus(PROPERTIES.failedRetention()));
        }

        @Test
        void failedEventsAreKeptLongerThanProcessedOnesByDefault() {
            assertEquals(true, PROPERTIES.failedRetention().compareTo(PROPERTIES.processedRetention()) > 0);
        }
    }

    @Nested
    class Scheduling {
        @Test
        void aRunOnAnotherInstanceHoldingTheLockDeletesNothing() {
            locks.holdElsewhere(WebhookEventRetentionJob.LOCK);

            job.run();

            verify(queue, never()).purge(any(), any());
        }

        @Test
        void aDatabaseFailureDoesNotStopTheSchedule() {
            when(queue.purge(any(), any())).thenThrow(new IllegalStateException("database down"));

            assertDoesNotThrow(() -> job.run());
        }
    }
}
