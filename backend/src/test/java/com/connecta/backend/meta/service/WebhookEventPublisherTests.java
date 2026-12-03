package com.connecta.backend.meta.service;

import static com.connecta.backend.config.WebhookQueueConfig.WEBHOOK_EVENTS_QUEUE;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.rabbit.core.RabbitOperations;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

class WebhookEventPublisherTests {

    private final UUID eventId = UUID.randomUUID();
    private RabbitTemplate rabbit;
    private RabbitOperations operations;
    private WebhookEventPublisher publisher;

    @BeforeEach
    void setUp() {
        rabbit = mock(RabbitTemplate.class);
        operations = mock(RabbitOperations.class);
        publisher = new WebhookEventPublisher(rabbit);
    }

    /** Runs the callback given to {@code invoke} against the mocked channel operations, as the template would. */
    @SuppressWarnings("unchecked")
    private void invokeRunsTheCallback() {
        when(rabbit.invoke(any(RabbitOperations.OperationsCallback.class))).thenAnswer(call -> {
            RabbitOperations.OperationsCallback<Object> callback = call.getArgument(0);
            return callback.doInRabbit(operations);
        });
    }

    @Nested
    class Publish {

        @Test
        void sendsOnlyTheEventIdToTheQueueAndWaitsForTheBrokerConfirm() {
            invokeRunsTheCallback();

            assertTrue(publisher.publish(eventId));

            verify(operations).convertAndSend(WEBHOOK_EVENTS_QUEUE, eventId.toString());
            verify(operations).waitForConfirmsOrDie(WebhookEventPublisher.CONFIRM_TIMEOUT.toMillis());
        }

        @Test
        void aBrokerThatIsDownIsReportedNotThrown() {
            when(rabbit.invoke(any(RabbitOperations.OperationsCallback.class)))
                    .thenThrow(new AmqpConnectException(new java.io.IOException("refused")));

            assertFalse(publisher.publish(eventId));
        }
    }

    @Nested
    class AfterCommit {

        @Test
        void aStoredEventIsPublishedWithItsId() {
            invokeRunsTheCallback();

            publisher.onStored(new WebhookEventStored(eventId));

            verify(operations).convertAndSend(WEBHOOK_EVENTS_QUEUE, eventId.toString());
        }

        @Test
        void aFailedPublishNeverFailsTheDelivery() {
            when(rabbit.invoke(any(RabbitOperations.OperationsCallback.class)))
                    .thenThrow(new AmqpConnectException(new java.io.IOException("refused")));

            assertDoesNotThrow(() -> publisher.onStored(new WebhookEventStored(eventId)));
        }
    }
}
