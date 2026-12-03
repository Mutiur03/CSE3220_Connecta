package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How replies leave through the outbound queue (app.outbound.*; the sweep interval is read by its schedule). A
 * blank or non-positive value falls back to the default, so a bad setting can never mean no queue, endless
 * retries or a reply that is never swept.
 *
 * @param shards number of outbound queues, one consumer each; a conversation always uses the same one, so its
 *        replies leave in order. Changing it while replies are queued may reorder those replies once
 * @param maxAttempts Meta calls after which a reply that keeps being throttled or unreachable is marked failed
 * @param retryBackoff wait before the second attempt; attempt n waits n times as long, unless Meta says how long
 * @param republishAfter how long a QUEUED reply may sit unpicked before the sweeper publishes it again
 * @param sendingTimeout how long a reply may stay SENDING before the sweeper marks it UNCERTAIN; longer than the
 *        Meta read timeout
 * @param batchSize most replies the sweeper handles in one run
 */
@ConfigurationProperties(prefix = "app.outbound")
public record OutboundQueueProperties(int shards, int maxAttempts, Duration retryBackoff, Duration republishAfter,
        Duration sendingTimeout, int batchSize) {

    static final int DEFAULT_SHARDS = 4;
    static final int DEFAULT_MAX_ATTEMPTS = 5;
    static final Duration DEFAULT_RETRY_BACKOFF = Duration.ofSeconds(30);
    static final Duration DEFAULT_REPUBLISH_AFTER = Duration.ofSeconds(15);
    static final Duration DEFAULT_SENDING_TIMEOUT = Duration.ofMinutes(2);
    static final int DEFAULT_BATCH_SIZE = 100;

    public OutboundQueueProperties {
        shards = shards > 0 ? shards : DEFAULT_SHARDS;
        maxAttempts = maxAttempts > 0 ? maxAttempts : DEFAULT_MAX_ATTEMPTS;
        retryBackoff = positive(retryBackoff) ? retryBackoff : DEFAULT_RETRY_BACKOFF;
        republishAfter = positive(republishAfter) ? republishAfter : DEFAULT_REPUBLISH_AFTER;
        sendingTimeout = positive(sendingTimeout) ? sendingTimeout : DEFAULT_SENDING_TIMEOUT;
        batchSize = batchSize > 0 ? batchSize : DEFAULT_BATCH_SIZE;
    }

    private static boolean positive(Duration value) {
        return value != null && !value.isZero() && !value.isNegative();
    }

    /** All defaults, for tests. */
    public static OutboundQueueProperties defaults() {
        return new OutboundQueueProperties(0, 0, null, null, null, 0);
    }
}
