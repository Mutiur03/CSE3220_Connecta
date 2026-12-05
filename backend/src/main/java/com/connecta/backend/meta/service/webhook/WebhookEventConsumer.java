package com.connecta.backend.meta.service.webhook;

import static com.connecta.backend.config.WebhookQueueConfig.WEBHOOK_EVENTS_QUEUE;

import com.connecta.backend.config.MetaWebhookWorkerProperties;
import com.connecta.backend.meta.domain.MetaWebhookEvent;
import com.connecta.backend.meta.domain.WebhookObject;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookEventConsumer {
    static final String PROCESSING_METER = "meta.webhook.processing";
    static final String PROCESSED = "processed";
    static final String RETRIED = "retried";
    static final String FAILED = "failed";
    private static final String RESULT_TAG = "result";

    private final WebhookEventQueue queue;
    private final WebhookEventProcessor processor;
    private final MetaWebhookWorkerProperties properties;
    private final ObjectMapper json;
    private final Clock clock;
    private final MeterRegistry meters;

    @RabbitListener(queues = WEBHOOK_EVENTS_QUEUE)
    void onMessage(String eventId) {
        try {
            handle(UUID.fromString(eventId));
        } catch (IllegalArgumentException e) {
            log.warn("Webhook queue message is not an event id, dropped");
        }
    }

    public boolean handle(UUID eventId) {
        Instant now = clock.instant();
        Optional<MetaWebhookEvent> claimed = queue.claim(eventId, now, now.minus(properties.retryBackoff()));
        claimed.ifPresent(this::process);
        return claimed.isPresent();
    }

    private void process(MetaWebhookEvent event) {
        try {
            for (JsonNode entry : json.readTree(event.getPayload()).path("entry")) {
                processEntry(event.getObject(), entry);
            }
        } catch (RuntimeException e) {
            giveUpOrRetry(event, e);
            return;
        }
        queue.markProcessed(event.getId(), clock.instant());
        count(PROCESSED);
    }

    private void processEntry(WebhookObject object, JsonNode entry) {
        try {
            processor.processEntry(object, entry);
        } catch (DataIntegrityViolationException e) {
            log.debug("Webhook entry raced another writer; running it again");
            processor.processEntry(object, entry);
        }
    }

    private void giveUpOrRetry(MetaWebhookEvent event, RuntimeException cause) {
        Instant now = clock.instant();
        boolean tooOld = !event.getReceivedAt().plus(properties.maxAge()).isAfter(now);
        if (event.getAttempts() >= properties.maxAttempts() || tooOld) {
            queue.markFailed(event.getId(), now);
            log.warn("Webhook event {} failed after {} attempts, giving up: {}", event.getId(),
                    event.getAttempts(), cause.getClass().getSimpleName());
            count(FAILED);
            return;
        }
        log.warn("Webhook event {} attempt {} failed, will retry: {}", event.getId(), event.getAttempts(),
                cause.getClass().getSimpleName());
        count(RETRIED);
    }

    private void count(String result) {
        meters.counter(PROCESSING_METER, RESULT_TAG, result).increment();
    }
}
