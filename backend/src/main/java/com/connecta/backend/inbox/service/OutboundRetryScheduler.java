package com.connecta.backend.inbox.service;

import java.time.Clock;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Puts a reply that is waiting for a retry back on the broker at the moment it falls due (Observer of
 * {@link OutboundRetryScheduled}, after the transaction that requeued it commits). The wait is measured on the
 * injected clock and run on the scheduler's own, so a clock moved by hand in a test does not fire it early. The
 * timer lives in memory: if the process stops, {@link OutboundMessageSweeper} finds the reply later, which is its
 * job as the safety net. A publish that fails here is logged by the publisher and left to the sweeper too.
 */
@Component
@RequiredArgsConstructor
public class OutboundRetryScheduler {

    private final TaskScheduler scheduler;
    private final OutboundMessagePublisher publisher;
    private final Clock clock;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onRetryScheduled(OutboundRetryScheduled retry) {
        Duration wait = Duration.between(clock.instant(), retry.dueAt());
        if (wait.isNegative()) {
            wait = Duration.ZERO;
        }
        scheduler.schedule(() -> publisher.publish(retry.messageId(), retry.conversationId()),
                scheduler.getClock().instant().plus(wait));
    }
}
