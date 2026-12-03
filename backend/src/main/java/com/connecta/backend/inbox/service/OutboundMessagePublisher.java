package com.connecta.backend.inbox.service;

import com.connecta.backend.config.OutboundQueues;
import java.time.Duration;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tells the broker that a stored reply is waiting (Observer: reacts to {@link OutboundMessageQueued} after the
 * transaction that stored it commits; producer of the producer-consumer queue). The message goes to the shard queue
 * of its conversation and the publish waits for the broker's confirm. A failed publish is only logged: the reply is
 * already stored, and {@link OutboundMessageSweeper} publishes it again.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboundMessagePublisher {

    static final Duration CONFIRM_TIMEOUT = Duration.ofSeconds(2);

    private final RabbitTemplate rabbit;
    private final OutboundQueues queues;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onQueued(OutboundMessageQueued queued) {
        publish(queued.messageId(), queued.conversationId());
    }

    /** Publishes the reply id and waits for the broker's confirm. False when the broker did not take it. */
    public boolean publish(UUID messageId, UUID conversationId) {
        try {
            rabbit.invoke(operations -> {
                operations.convertAndSend(queues.queueFor(conversationId), messageId.toString());
                operations.waitForConfirmsOrDie(CONFIRM_TIMEOUT.toMillis());
                return true;
            });
            return true;
        } catch (AmqpException e) {
            log.warn("Outbound reply {} not published, the sweeper will retry: {}", messageId,
                    e.getClass().getSimpleName());
            return false;
        }
    }
}
