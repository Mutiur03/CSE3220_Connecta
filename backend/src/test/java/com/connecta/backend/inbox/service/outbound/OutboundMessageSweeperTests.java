package com.connecta.backend.inbox.service.outbound;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.common.service.InMemoryLocks;
import com.connecta.backend.config.OutboundQueueProperties;
import com.connecta.backend.inbox.service.outbound.OutboundMessageQueue.QueuedReply;
import com.connecta.backend.support.TestClock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class OutboundMessageSweeperTests {
    private static final OutboundQueueProperties PROPERTIES = OutboundQueueProperties.defaults();

    private final QueuedReply first = new QueuedReply(UUID.randomUUID(), UUID.randomUUID());
    private final QueuedReply second = new QueuedReply(UUID.randomUUID(), UUID.randomUUID());
    private final InMemoryLocks locks = new InMemoryLocks();
    private OutboundMessageQueue queue;
    private OutboundMessagePublisher publisher;
    private OutboundMessageSweeper sweeper;

    @BeforeEach
    void setUp() {
        queue = mock(OutboundMessageQueue.class);
        publisher = mock(OutboundMessagePublisher.class);
        sweeper = new OutboundMessageSweeper(queue, publisher, PROPERTIES, locks, TestClock.FIXED);
    }

    @Nested
    class Republishing {
        @Test
        void looksForDueRepliesUntouchedForTheRepublishDelayUpToOneBatch() {
            sweeper.republishStale();

            verify(queue).staleQueued(TestClock.NOW.minus(PROPERTIES.republishAfter()), PROPERTIES.batchSize());
        }

        @Test
        void aReplyNeverPickedUpIsPublishedAgainToItsConversationsShardAndTouched() {
            when(queue.staleQueued(any(), anyInt())).thenReturn(List.of(first, second));
            when(publisher.publish(any(), any())).thenReturn(true);

            assertEquals(2, sweeper.republishStale());

            verify(publisher).publish(first.messageId(), first.conversationId());
            verify(publisher).publish(second.messageId(), second.conversationId());
            verify(queue).touch(List.of(first.messageId(), second.messageId()), TestClock.NOW);
        }

        @Test
        void stopsAtTheFirstPublishTheBrokerRefusesAndTouchesOnlyWhatWasPublished() {
            when(queue.staleQueued(any(), anyInt())).thenReturn(List.of(first, second));
            when(publisher.publish(first.messageId(), first.conversationId())).thenReturn(true);
            when(publisher.publish(second.messageId(), second.conversationId())).thenReturn(false);

            assertEquals(1, sweeper.republishStale());

            verify(queue).touch(List.of(first.messageId()), TestClock.NOW);
        }

        @Test
        void aBrokerThatIsDownPublishesNothingAndLeavesTheRepliesDueForTheNextSweep() {
            when(queue.staleQueued(any(), anyInt())).thenReturn(List.of(first));
            when(publisher.publish(any(), any())).thenReturn(false);

            assertEquals(0, sweeper.republishStale());

            verify(queue).touch(List.of(), TestClock.NOW);
        }

        @Test
        void nothingStaleMeansNothingPublished() {
            assertEquals(0, sweeper.republishStale());

            verify(publisher, never()).publish(any(), any());
        }
    }

    @Nested
    class StuckSending {
        @Test
        void repliesHeldInSendingLongerThanTheTimeoutAreCutOffByTheClock() {
            when(queue.expireStuck(any(), anyInt())).thenReturn(2);

            assertEquals(2, sweeper.expireStuck());

            verify(queue).expireStuck(TestClock.NOW.minus(PROPERTIES.sendingTimeout()), PROPERTIES.batchSize());
        }

        @Test
        void aStuckReplyIsNeverPublishedAgainByTheExpirySweep() {
            sweeper.expireStuck();

            verify(publisher, never()).publish(any(), any());
        }
    }

    @Nested
    class Scheduling {
        @Test
        void aRunDoesBothStepsStuckRepliesFirst() {
            when(queue.staleQueued(any(), anyInt())).thenReturn(List.of(first));
            when(publisher.publish(any(), any())).thenReturn(true);

            sweeper.run();

            var order = org.mockito.Mockito.inOrder(queue, publisher);
            order.verify(queue).expireStuck(any(), anyInt());
            order.verify(publisher).publish(first.messageId(), first.conversationId());
        }

        @Test
        void aRunOnAnotherInstanceHoldingTheLockDoesNothing() {
            locks.holdElsewhere(OutboundMessageSweeper.LOCK);
            when(queue.staleQueued(any(), anyInt())).thenReturn(List.of(first));

            sweeper.run();

            verify(publisher, never()).publish(any(), any());
            verify(queue, never()).expireStuck(any(), anyInt());
        }

        @Test
        void theLockIsFreeAgainAfterARun() {
            sweeper.run();

            assertFalse(locks.isHeld(OutboundMessageSweeper.LOCK));
        }

        @Test
        void aDatabaseFailureDoesNotStopTheSchedule() {
            when(queue.expireStuck(any(), anyInt())).thenThrow(new IllegalStateException("database down"));

            assertDoesNotThrow(() -> sweeper.run());
        }
    }
}
