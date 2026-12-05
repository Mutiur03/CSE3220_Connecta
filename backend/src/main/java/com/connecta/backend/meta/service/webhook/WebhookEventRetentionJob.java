package com.connecta.backend.meta.service.webhook;

import com.connecta.backend.common.service.AdvisoryLockService;
import com.connecta.backend.config.MetaWebhookWorkerProperties;
import java.time.Clock;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookEventRetentionJob {
    static final String LOCK = "job:webhook-event-retention";

    private final WebhookEventQueue queue;
    private final MetaWebhookWorkerProperties properties;
    private final AdvisoryLockService locks;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${app.meta.webhook.retention.interval:6h}",
            initialDelayString = "${app.meta.webhook.retention.interval:6h}")
    void run() {
        try {
            locks.runExclusively(LOCK, () -> purge());
        } catch (RuntimeException e) {
            log.warn("Webhook event retention failed: {}", e.getClass().getSimpleName());
        }
    }

    public int purge() {
        Instant now = clock.instant();
        int removed = queue.purge(now.minus(properties.processedRetention()), now.minus(properties.failedRetention()));
        if (removed > 0) {
            log.info("Webhook event retention removed {} events", removed);
        }
        return removed;
    }
}
