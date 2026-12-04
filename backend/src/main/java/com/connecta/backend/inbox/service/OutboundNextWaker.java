package com.connecta.backend.inbox.service;

import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Wakes the next reply of a conversation when the one in front of it settled (Observer of
 * {@link OutboundHeadSettled}, after the transaction commits). Replies are claimed in order, so one that reached the
 * consumer while an earlier one was still unsent was skipped and dropped from the broker; without this it would wait
 * for the sweeper. Only a reply that is QUEUED and due is published: a retry that is not due yet has its own timer
 * ({@link OutboundRetryScheduler}). A duplicate publish is harmless, because the consumer claims atomically.
 */
@Component
@RequiredArgsConstructor
public class OutboundNextWaker {

    private final OutboundMessageQueue queue;
    private final OutboundMessagePublisher publisher;
    private final Clock clock;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onHeadSettled(OutboundHeadSettled settled) {
        queue.nextDue(settled.conversationId(), clock.instant())
                .ifPresent(next -> publisher.publish(next.messageId(), next.conversationId()));
    }
}
