package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.meta.rate-limit")
public record MetaRateLimitProperties(int appUsageThreshold, Duration baseBackoff, Duration maxBackoff) {
    static final int DEFAULT_APP_USAGE_THRESHOLD = 90;
    static final int MAX_PERCENT = 100;
    static final Duration DEFAULT_BASE_BACKOFF = Duration.ofMinutes(5);
    static final Duration DEFAULT_MAX_BACKOFF = Duration.ofHours(1);

    public MetaRateLimitProperties {
        appUsageThreshold = appUsageThreshold > 0 && appUsageThreshold <= MAX_PERCENT ? appUsageThreshold
                : DEFAULT_APP_USAGE_THRESHOLD;
        baseBackoff = positive(baseBackoff) ? baseBackoff : DEFAULT_BASE_BACKOFF;
        maxBackoff = positive(maxBackoff) && maxBackoff.compareTo(baseBackoff) >= 0 ? maxBackoff
                : DEFAULT_MAX_BACKOFF.compareTo(baseBackoff) >= 0 ? DEFAULT_MAX_BACKOFF : baseBackoff;
    }

    private static boolean positive(Duration value) {
        return value != null && !value.isZero() && !value.isNegative();
    }

    public static MetaRateLimitProperties defaults() {
        return new MetaRateLimitProperties(0, null, null);
    }
}
