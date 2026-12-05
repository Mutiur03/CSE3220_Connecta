package com.connecta.backend.meta.service.webhook;

import static com.connecta.backend.config.WebhookQueueConfig.WEBHOOK_EVENTS_QUEUE;

import java.time.Duration;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookEventPublisher {
    static final Duration CONFIRM_TIMEOUT = Duration.ofSeconds(2);

    private final RabbitTemplate rabbit;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onStored(WebhookEventStored stored) {
        publish(stored.eventId());
    }

    public boolean publish(UUID eventId) {
        try {
            rabbit.invoke(operations -> {
                operations.convertAndSend(WEBHOOK_EVENTS_QUEUE, eventId.toString());
                operations.waitForConfirmsOrDie(CONFIRM_TIMEOUT.toMillis());
                return true;
            });
            return true;
        } catch (AmqpException e) {
            log.warn("Webhook event {} not published, the sweeper will retry: {}", eventId,
                    e.getClass().getSimpleName());
            return false;
        }
    }
}
