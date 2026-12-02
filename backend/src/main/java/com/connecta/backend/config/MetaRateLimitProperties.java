package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How the Meta reads back off when Graph throttles (app.meta.rate-limit.*). A value out of range falls back to the
 * default, so a bad setting can never turn the back-off off.
 *
 * @param appUsageThreshold percentage (1 to 100) of any X-App-Usage or X-Business-Use-Case-Usage figure at which
 *        reads stop before Meta starts refusing them
 * @param baseBackoff first wait when Meta gives no regain time; doubles on each throttle in a row
 * @param maxBackoff ceiling of that doubling
 */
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

    /** All defaults, for tests. */
    public static MetaRateLimitProperties defaults() {
        return new MetaRateLimitProperties(0, null, null);
    }
}
