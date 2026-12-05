package com.connecta.backend.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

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

    public OutboundQueueProperties(int shards, int maxAttempts, Duration retryBackoff, Duration republishAfter,
            Duration sendingTimeout, int batchSize) {
        this(shards, maxAttempts, retryBackoff, republishAfter, sendingTimeout, batchSize, null, 0, 0);
    }

    private static boolean positive(Duration value) {
        return value != null && !value.isZero() && !value.isNegative();
    }

    public static OutboundQueueProperties defaults() {
        return new OutboundQueueProperties(0, 0, null, null, null, 0);
    }
}
