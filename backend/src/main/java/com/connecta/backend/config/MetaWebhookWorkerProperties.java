package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The worker that processes stored webhook events (app.meta.webhook.worker.*; the run interval,
 * app.meta.webhook.worker.delay, is read by the schedule itself). A blank or non-positive value falls
 * back to the default, so a bad setting can never make the worker unbounded or retry forever.
 *
 * @param batchSize most events claimed in one run
 * @param maxAttempts attempts after which a failing event is marked failed
 * @param retryBackoff least time between two attempts at the same event
 * @param maxAge age after which a failing event is marked failed instead of retried
 */
@ConfigurationProperties(prefix = "app.meta.webhook.worker")
public record MetaWebhookWorkerProperties(int batchSize, int maxAttempts, Duration retryBackoff,
        Duration maxAge) {

    static final int DEFAULT_BATCH_SIZE = 20;
    static final int DEFAULT_MAX_ATTEMPTS = 10;
    static final Duration DEFAULT_RETRY_BACKOFF = Duration.ofMinutes(1);
    static final Duration DEFAULT_MAX_AGE = Duration.ofHours(24);

    public MetaWebhookWorkerProperties {
        batchSize = batchSize > 0 ? batchSize : DEFAULT_BATCH_SIZE;
        maxAttempts = maxAttempts > 0 ? maxAttempts : DEFAULT_MAX_ATTEMPTS;
        retryBackoff = positive(retryBackoff) ? retryBackoff : DEFAULT_RETRY_BACKOFF;
        maxAge = positive(maxAge) ? maxAge : DEFAULT_MAX_AGE;
    }

    private static boolean positive(Duration value) {
        return value != null && !value.isZero() && !value.isNegative();
    }

    /** All defaults, for tests. */
    public static MetaWebhookWorkerProperties defaults() {
        return new MetaWebhookWorkerProperties(0, 0, null, null);
    }
}
