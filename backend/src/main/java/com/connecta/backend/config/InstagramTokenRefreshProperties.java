package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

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

    public static InstagramTokenRefreshProperties defaults() {
        return new InstagramTokenRefreshProperties(null, null, null);
    }
}
