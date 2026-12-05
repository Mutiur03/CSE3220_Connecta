package com.connecta.backend.inbox.service.outbound;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

import com.connecta.backend.support.TestClock;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OutboundNextWakerTests {
    @Mock
    OutboundMessageQueue queue;

    @Mock
    OutboundMessagePublisher publisher;

    private final UUID conversationId = UUID.randomUUID();
    private final UUID nextId = UUID.randomUUID();
    OutboundNextWaker waker;

    @BeforeEach
    void setUp() {
        waker = new OutboundNextWaker(queue, publisher, TestClock.FIXED);
    }

    @Test
    void theNextDueReplyIsPublishedWhenTheOneInFrontSettled() {
        when(queue.nextDue(conversationId, TestClock.NOW))
                .thenReturn(Optional.of(new OutboundMessageQueue.QueuedReply(nextId, conversationId)));

        waker.onHeadSettled(new OutboundHeadSettled(conversationId));

        verify(publisher).publish(nextId, conversationId);
    }

    @Test
    void nothingIsPublishedWhenTheNextIsBeingSentOrWaitsForARetryOrDoesNotExist() {
        when(queue.nextDue(conversationId, TestClock.NOW)).thenReturn(Optional.empty());

        waker.onHeadSettled(new OutboundHeadSettled(conversationId));

        verify(publisher, never()).publish(any(), any());
        verifyNoInteractions(publisher);
    }
}
