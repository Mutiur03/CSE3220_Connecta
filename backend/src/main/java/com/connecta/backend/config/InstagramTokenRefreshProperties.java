package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The scheduled refresh of Instagram long-lived tokens (app.meta.token-refresh.*). Meta's tokens last 60 days and
 * can be refreshed once they are 24 hours old, while still valid. A blank or non-positive value falls back to the
 * default.
 *
 * @param enabled false turns the refresh off; null means on
 * @param interval time between runs, also the delay before the first one
 * @param refreshBefore a token is refreshed once it expires within this window
 */
@ConfigurationProperties(prefix = "app.meta.token-refresh")
public record InstagramTokenRefreshProperties(Boolean enabled, Duration interval, Duration refreshBefore) {

    static final Duration DEFAULT_INTERVAL = Duration.ofHours(12);
    static final Duration DEFAULT_REFRESH_BEFORE = Duration.ofDays(10);

    public InstagramTokenRefreshProperties {
        enabled = enabled == null || enabled;
        interval = positive(interval) ? interval : DEFAULT_INTERVAL;
        refreshBefore = positive(refreshBefore) ? refreshBefore : DEFAULT_REFRESH_BEFORE;
    }

    private static boolean positive(Duration value) {
        return value != null && !value.isZero() && !value.isNegative();
    }

    /** All defaults, for tests. */
    public static InstagramTokenRefreshProperties defaults() {
        return new InstagramTokenRefreshProperties(null, null, null);
    }
}
