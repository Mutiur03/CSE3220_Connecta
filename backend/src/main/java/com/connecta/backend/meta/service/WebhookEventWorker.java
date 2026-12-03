package com.connecta.backend.meta.service;

import com.connecta.backend.config.MetaWebhookWorkerProperties;
import com.connecta.backend.meta.domain.MetaWebhookEvent;
import com.connecta.backend.meta.domain.WebhookObject;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Processes stored webhook events (a DB-backed work queue): every app.meta.webhook.worker.delay it claims a batch
 * from {@link WebhookEventQueue} and hands each entry to {@link WebhookEventProcessor} in its own transaction. An
 * event whose entries all succeed is marked processed. A failing entry leaves the event pending; it is claimed
 * again after the retry back-off and re-runs every entry, which is safe because delivered messages are recorded
 * and skipped. After max-attempts, or once a failing event is older than max-age, it is marked failed. Logs the
 * event id, attempt count and exception class only, never the payload.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookEventWorker {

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

    @Scheduled(fixedDelayString = "${app.meta.webhook.worker.delay:2s}",
            initialDelayString = "${app.meta.webhook.worker.delay:2s}")
    void run() {
        try {
            processPending();
        } catch (RuntimeException e) {
            log.warn("Webhook worker run failed: {}", e.getClass().getSimpleName());
        }
    }

    /** Claims one batch and processes it. Returns how many events were claimed. */
    public int processPending() {
        Instant now = clock.instant();
        // ponytail: fixed back-off between attempts; make it grow with attempts if Meta outages need it.
        List<MetaWebhookEvent> batch = queue.claim(now, now.minus(properties.retryBackoff()),
                properties.batchSize());
        batch.forEach(this::process);
        return batch.size();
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

    /**
     * A unique-key violation means another writer (a duplicate delivery on another worker, or the history import)
     * stored the same row first. PostgreSQL raises it only once that writer committed, and it poisons the failed
     * transaction, so the entry is run once more in a fresh one: the rows are visible now and are skipped.
     */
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
