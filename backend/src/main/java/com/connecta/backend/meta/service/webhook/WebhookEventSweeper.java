package com.connecta.backend.meta.service.webhook;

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
