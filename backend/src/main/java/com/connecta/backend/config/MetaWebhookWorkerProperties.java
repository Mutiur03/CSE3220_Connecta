package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How stored webhook events are processed and kept (app.meta.webhook.worker.*; the sweep and retention run
 * intervals are read by their schedules). A blank or non-positive value falls back to the default, so a bad
 * setting can never make processing unbounded, retry forever or keep events for ever.
 *
 * @param batchSize most events the sweeper republishes in one run
 * @param maxAttempts attempts after which a failing event is marked failed
 * @param retryBackoff least time between two attempts at the same event, and how long an event may sit
 *        unpicked before the sweeper publishes it again
 * @param maxAge age after which a failing event is marked failed instead of retried
 * @param processedRetention how long a processed event (and its raw payload) is kept
 * @param failedRetention how long a failed event is kept for inspection
 */
@ConfigurationProperties(prefix = "app.meta.webhook.worker")
public record MetaWebhookWorkerProperties(int batchSize, int maxAttempts, Duration retryBackoff,
        Duration maxAge, Duration processedRetention, Duration failedRetention) {

    static final int DEFAULT_BATCH_SIZE = 100;
    static final int DEFAULT_MAX_ATTEMPTS = 10;
    static final Duration DEFAULT_RETRY_BACKOFF = Duration.ofMinutes(1);
    static final Duration DEFAULT_MAX_AGE = Duration.ofHours(24);
    static final Duration DEFAULT_PROCESSED_RETENTION = Duration.ofDays(14);
    static final Duration DEFAULT_FAILED_RETENTION = Duration.ofDays(30);

    public MetaWebhookWorkerProperties {
        batchSize = batchSize > 0 ? batchSize : DEFAULT_BATCH_SIZE;
        maxAttempts = maxAttempts > 0 ? maxAttempts : DEFAULT_MAX_ATTEMPTS;
        retryBackoff = positive(retryBackoff) ? retryBackoff : DEFAULT_RETRY_BACKOFF;
        maxAge = positive(maxAge) ? maxAge : DEFAULT_MAX_AGE;
        processedRetention = positive(processedRetention) ? processedRetention : DEFAULT_PROCESSED_RETENTION;
        failedRetention = positive(failedRetention) ? failedRetention : DEFAULT_FAILED_RETENTION;
    }

    private static boolean positive(Duration value) {
        return value != null && !value.isZero() && !value.isNegative();
    }

    /** All defaults, for tests. */
    public static MetaWebhookWorkerProperties defaults() {
        return new MetaWebhookWorkerProperties(0, 0, null, null, null, null);
    }
}
