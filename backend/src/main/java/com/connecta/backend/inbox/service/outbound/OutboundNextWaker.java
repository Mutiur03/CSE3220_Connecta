package com.connecta.backend.inbox.service.outbound;

import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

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
