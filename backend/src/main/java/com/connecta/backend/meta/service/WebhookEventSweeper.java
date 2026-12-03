package com.connecta.backend.meta.service;

import com.connecta.backend.common.service.AdvisoryLockService;
import com.connecta.backend.config.MetaWebhookWorkerProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The safety net behind the broker: the stored event is the truth, the queue is only a fast path. Every interval it
 * publishes again each pending event that nothing has touched for the retry back-off: a publish that failed
 * (broker down), a queue that lost its messages (volume lost), a crash between commit and publish, or a failed
 * attempt waiting to be retried. A duplicate message is harmless, because the consumer claims the event and skips
 * one that is done. Runs on one instance at a time.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookEventSweeper {

    static final String LOCK = "job:webhook-event-sweeper";

    private final WebhookEventQueue queue;
    private final WebhookEventPublisher publisher;
    private final MetaWebhookWorkerProperties properties;
    private final AdvisoryLockService locks;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${app.meta.webhook.sweep.interval:30s}",
            initialDelayString = "${app.meta.webhook.sweep.interval:30s}")
    void run() {
        try {
            locks.runExclusively(LOCK, () -> republishStale());
        } catch (RuntimeException e) {
            log.warn("Webhook sweep failed: {}", e.getClass().getSimpleName());
        }
    }

    /** Publishes again the stale pending events, up to one batch. Returns how many the broker took. */
    public int republishStale() {
        Instant cutoff = clock.instant().minus(properties.retryBackoff());
        List<UUID> stale = queue.stalePending(cutoff, properties.batchSize());
        int published = 0;
        for (UUID eventId : stale) {
            if (!publisher.publish(eventId)) {
                break;
            }
            published++;
        }
        if (!stale.isEmpty()) {
            log.info("Webhook sweep: {} of {} stale events published again", published, stale.size());
        }
        return published;
    }
}
