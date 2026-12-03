package com.connecta.backend.meta.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.MetaWebhookWorkerProperties;
import com.connecta.backend.meta.domain.MetaWebhookEvent;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.ObjectMapper;

class WebhookEventConsumerTests {

    private static final String TWO_ENTRIES = "{\"object\":\"page\",\"entry\":[{\"id\":\"p1\"},{\"id\":\"p2\"}]}";
    private static final String NO_ENTRY = "{\"object\":\"page\",\"entry\":[]}";
    private static final MetaWebhookWorkerProperties PROPERTIES = MetaWebhookWorkerProperties.defaults();

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private WebhookEventQueue queue;
    private WebhookEventProcessor processor;
    private WebhookEventConsumer consumer;
    private MetaWebhookEvent current;

    @BeforeEach
    void setUp() {
        queue = mock(WebhookEventQueue.class);
        processor = mock(WebhookEventProcessor.class);
        consumer = new WebhookEventConsumer(queue, processor, PROPERTIES, new ObjectMapper(), TestClock.FIXED, meters);
    }

    /** A claimed event: received at {@code receivedAt}, already tried {@code attempts} times (this claim included). */
    private MetaWebhookEvent claimed(String payload, Instant receivedAt, int attempts) {
        MetaWebhookEvent event = new MetaWebhookEvent(WebhookObject.PAGE, payload, receivedAt);
        TestUsers.set(event, "id", UUID.randomUUID());
        for (int i = 0; i < attempts; i++) {
            event.recordAttempt(TestClock.NOW);
        }
        when(queue.claim(eq(event.getId()), any(), any())).thenReturn(Optional.of(event));
        current = event;
        return event;
    }

    private MetaWebhookEvent claimed(String payload) {
        return claimed(payload, TestClock.NOW, 1);
    }

    private double counted(String result) {
        return meters.counter(WebhookEventConsumer.PROCESSING_METER, "result", result).count();
    }

    private void failOnSecondEntry(RuntimeException failure) {
        doNothing().doThrow(failure).when(processor).processEntry(any(), any());
    }

    @Nested
    class Claiming {

        @Test
        void claimsTheEventUnlessItWasTriedWithinTheBackoff() {
            UUID id = UUID.randomUUID();

            consumer.handle(id);

            verify(queue).claim(id, TestClock.NOW, TestClock.NOW.minus(PROPERTIES.retryBackoff()));
        }

        @Test
        void reportsThatAnEventWasTaken() {
            MetaWebhookEvent event = claimed(NO_ENTRY);

            assertTrue(consumer.handle(event.getId()));
        }

        @Test
        void anEventThatIsDoneGivenUpOrHeldIsSkipped() {
            UUID id = UUID.randomUUID();
            when(queue.claim(eq(id), any(), any())).thenReturn(Optional.empty());

            assertFalse(consumer.handle(id));

            verify(processor, never()).processEntry(any(), any());
            verify(queue, never()).markProcessed(any(), any());
        }

        @Test
        void aMessageThatIsNotAnEventIdIsDroppedWithoutFailing() {
            assertDoesNotThrow(() -> consumer.onMessage("not-a-uuid"));

            verify(queue, never()).claim(any(), any(), any());
        }

        @Test
        void aMessageHandsItsEventIdToTheClaim() {
            MetaWebhookEvent event = claimed(NO_ENTRY);

            consumer.onMessage(event.getId().toString());

            verify(queue).markProcessed(event.getId(), TestClock.NOW);
        }
    }

    @Nested
    class Processing {

        @Test
        void everyEntryIsProcessedThenTheEventIsMarkedProcessed() {
            MetaWebhookEvent event = claimed(TWO_ENTRIES);

            consumer.handle(current.getId());

            verify(processor, times(2)).processEntry(any(), any());
            verify(queue).markProcessed(event.getId(), TestClock.NOW);
            assertEquals(1.0, counted(WebhookEventConsumer.PROCESSED));
        }

        @Test
        void anEventWithNothingToRouteIsStillMarkedProcessed() {
            MetaWebhookEvent event = claimed(NO_ENTRY);

            consumer.handle(current.getId());

            verify(queue).markProcessed(event.getId(), TestClock.NOW);
        }

        @Test
        void aUniqueKeyRaceRunsTheEntryOnceMoreAndTheEventIsProcessed() {
            MetaWebhookEvent event = claimed("{\"object\":\"page\",\"entry\":[{\"id\":\"p1\"}]}");
            doThrow(new DataIntegrityViolationException("duplicate key")).doNothing()
                    .when(processor).processEntry(any(), any());

            consumer.handle(current.getId());

            verify(processor, times(2)).processEntry(any(), any());
            verify(queue).markProcessed(event.getId(), TestClock.NOW);
        }
    }

    @Nested
    class Failing {

        @Test
        void aFailingEntryKeepsTheEarlierOneAndLeavesTheEventForRetry() {
            claimed(TWO_ENTRIES);
            failOnSecondEntry(new IllegalStateException("poison"));

            consumer.handle(current.getId());

            verify(processor, times(2)).processEntry(any(), any());
            verify(queue, never()).markProcessed(any(), any());
            verify(queue, never()).markFailed(any(), any());
            assertEquals(1.0, counted(WebhookEventConsumer.RETRIED));
        }

        @Test
        void aRaceThatRepeatsIsAFailedAttempt() {
            claimed("{\"object\":\"page\",\"entry\":[{\"id\":\"p1\"}]}");
            doThrow(new DataIntegrityViolationException("duplicate key")).when(processor).processEntry(any(), any());

            consumer.handle(current.getId());

            verify(processor, times(2)).processEntry(any(), any());
            verify(queue, never()).markProcessed(any(), any());
            assertEquals(1.0, counted(WebhookEventConsumer.RETRIED));
        }

        @Test
        void aPoisonEventIsMarkedFailedAtTheLastAttempt() {
            MetaWebhookEvent event = claimed(TWO_ENTRIES, TestClock.NOW, PROPERTIES.maxAttempts());
            failOnSecondEntry(new IllegalStateException("poison"));

            consumer.handle(current.getId());

            verify(queue).markFailed(event.getId(), TestClock.NOW);
            assertEquals(1.0, counted(WebhookEventConsumer.FAILED));
            assertEquals(0.0, counted(WebhookEventConsumer.RETRIED));
        }

        @Test
        void aFailingEventOlderThanTheMaxAgeIsNotRetried() {
            Instant tooOld = TestClock.NOW.minus(PROPERTIES.maxAge());
            MetaWebhookEvent event = claimed(TWO_ENTRIES, tooOld, 1);
            failOnSecondEntry(new IllegalStateException("poison"));

            consumer.handle(current.getId());

            verify(queue).markFailed(event.getId(), TestClock.NOW);
            assertEquals(1.0, counted(WebhookEventConsumer.FAILED));
        }

        @Test
        void aFailingEventYoungerThanTheMaxAgeIsRetried() {
            claimed(TWO_ENTRIES, TestClock.NOW.minus(PROPERTIES.maxAge()).plus(Duration.ofMinutes(1)), 1);
            failOnSecondEntry(new IllegalStateException("poison"));

            consumer.handle(current.getId());

            verify(queue, never()).markFailed(any(), any());
            assertEquals(1.0, counted(WebhookEventConsumer.RETRIED));
        }
    }
}
