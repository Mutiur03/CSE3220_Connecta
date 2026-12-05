package com.connecta.backend.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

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
 * @param connectBackoff waits after the first, second, ... failure to open a connection to Meta (the reply is
 *        certainly not sent, and a network blip is usually short, so this starts small); the last value repeats
 * @param connectJitter spread of each connect wait, 0.2 meaning plus or minus 20 percent, so replies that failed
 *        together do not all come back together; between 0 and 1
 * @param connectMaxAttempts Meta calls after which a reply that keeps failing to connect is marked failed
 */
@ConfigurationProperties(prefix = "app.outbound")
public record OutboundQueueProperties(int shards, int maxAttempts, Duration retryBackoff, Duration republishAfter,
        Duration sendingTimeout, int batchSize, List<Duration> connectBackoff, double connectJitter,
        int connectMaxAttempts) {

    static final int DEFAULT_SHARDS = 4;
    static final int DEFAULT_MAX_ATTEMPTS = 5;
    static final Duration DEFAULT_RETRY_BACKOFF = Duration.ofSeconds(30);
    static final Duration DEFAULT_REPUBLISH_AFTER = Duration.ofSeconds(15);
    static final Duration DEFAULT_SENDING_TIMEOUT = Duration.ofMinutes(2);
    static final int DEFAULT_BATCH_SIZE = 100;
    /** 1, 2, 4, 8, 16, 30, 60, 60, 60 seconds: about four minutes of trying before a reply is given up. */
    static final List<Duration> DEFAULT_CONNECT_BACKOFF = List.of(Duration.ofSeconds(1), Duration.ofSeconds(2),
            Duration.ofSeconds(4), Duration.ofSeconds(8), Duration.ofSeconds(16), Duration.ofSeconds(30),
            Duration.ofSeconds(60), Duration.ofSeconds(60), Duration.ofSeconds(60));
    static final double DEFAULT_CONNECT_JITTER = 0.2;
    static final int DEFAULT_CONNECT_MAX_ATTEMPTS = DEFAULT_CONNECT_BACKOFF.size() + 1;

    @ConstructorBinding
    public OutboundQueueProperties {
        shards = shards > 0 ? shards : DEFAULT_SHARDS;
        maxAttempts = maxAttempts > 0 ? maxAttempts : DEFAULT_MAX_ATTEMPTS;
        retryBackoff = positive(retryBackoff) ? retryBackoff : DEFAULT_RETRY_BACKOFF;
        republishAfter = positive(republishAfter) ? republishAfter : DEFAULT_REPUBLISH_AFTER;
        sendingTimeout = positive(sendingTimeout) ? sendingTimeout : DEFAULT_SENDING_TIMEOUT;
        batchSize = batchSize > 0 ? batchSize : DEFAULT_BATCH_SIZE;
        connectBackoff = connectBackoff != null && !connectBackoff.isEmpty() && connectBackoff.stream()
                .allMatch(OutboundQueueProperties::positive) ? List.copyOf(connectBackoff) : DEFAULT_CONNECT_BACKOFF;
        connectJitter = connectJitter > 0 && connectJitter <= 1 ? connectJitter : DEFAULT_CONNECT_JITTER;
        connectMaxAttempts = connectMaxAttempts > 0 ? connectMaxAttempts : DEFAULT_CONNECT_MAX_ATTEMPTS;
    }

    /** The settings that predate the connect schedule; the connect settings take their defaults. */
    public OutboundQueueProperties(int shards, int maxAttempts, Duration retryBackoff, Duration republishAfter,
            Duration sendingTimeout, int batchSize) {
        this(shards, maxAttempts, retryBackoff, republishAfter, sendingTimeout, batchSize, null, 0, 0);
    }

    private static boolean positive(Duration value) {
        return value != null && !value.isZero() && !value.isNegative();
    }

    /** All defaults, for tests. */
    public static OutboundQueueProperties defaults() {
        return new OutboundQueueProperties(0, 0, null, null, null, 0);
    }
}
