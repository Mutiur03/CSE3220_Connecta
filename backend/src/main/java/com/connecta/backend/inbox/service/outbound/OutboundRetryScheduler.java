package com.connecta.backend.inbox.service.outbound;

import java.time.Clock;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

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
