package com.connecta.backend.inbox.service.outbound;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.OutboundQueueProperties;
import com.connecta.backend.config.OutboundQueues;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.rabbit.core.RabbitOperations;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.transaction.event.TransactionalEventListener;

class OutboundMessagePublisherTests {
    private final UUID messageId = UUID.randomUUID();
    private final UUID conversationId = UUID.randomUUID();
    private final OutboundQueues queues = new OutboundQueues(OutboundQueueProperties.defaults());
    private RabbitTemplate rabbit;
    private RabbitOperations operations;
    private OutboundMessagePublisher publisher;

    @BeforeEach
    void setUp() {
        rabbit = mock(RabbitTemplate.class);
        operations = mock(RabbitOperations.class);
        publisher = new OutboundMessagePublisher(rabbit, queues);
    }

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
        void sendsOnlyTheReplyIdToTheShardQueueOfItsConversationAndWaitsForTheConfirm() {
            invokeRunsTheCallback();

            assertTrue(publisher.publish(messageId, conversationId));

            verify(operations).convertAndSend(queues.queueFor(conversationId), messageId.toString());
            verify(operations).waitForConfirmsOrDie(OutboundMessagePublisher.CONFIRM_TIMEOUT.toMillis());
        }

        @Test
        @SuppressWarnings("unchecked")
        void aBrokerThatIsDownIsReportedNotThrown() {
            when(rabbit.invoke(any(RabbitOperations.OperationsCallback.class)))
                    .thenThrow(new AmqpConnectException(new java.io.IOException("refused")));

            assertFalse(publisher.publish(messageId, conversationId));
        }
    }

    @Nested
    class AfterCommit {
        @Test
        void theQueuedEventIsPublishedOnlyAfterTheTransactionCommits() throws NoSuchMethodException {
            var listener = OutboundMessagePublisher.class.getDeclaredMethod("onQueued", OutboundMessageQueued.class)
                    .getAnnotation(TransactionalEventListener.class);

            assertTrue(listener.phase() == org.springframework.transaction.event.TransactionPhase.AFTER_COMMIT);
        }

        @Test
        @SuppressWarnings("unchecked")
        void aFailedPublishAfterCommitIsNotAnErrorBecauseTheSweeperPublishesItAgain() {
            when(rabbit.invoke(any(RabbitOperations.OperationsCallback.class)))
                    .thenThrow(new AmqpConnectException(new java.io.IOException("refused")));

            assertDoesNotThrow(() -> publisher.onQueued(new OutboundMessageQueued(messageId, conversationId)));
        }

        @Test
        void thePublishCarriesTheConversationOfTheEvent() {
            invokeRunsTheCallback();

            publisher.onQueued(new OutboundMessageQueued(messageId, conversationId));

            verify(operations).convertAndSend(queues.queueFor(conversationId), messageId.toString());
        }
    }
}
