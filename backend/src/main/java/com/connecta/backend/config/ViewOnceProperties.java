package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.meta.view-once")
public record ViewOnceProperties(boolean hide, Duration markTtl, Duration cleanupInterval) {
    static final Duration DEFAULT_MARK_TTL = Duration.ofHours(1);
    static final Duration DEFAULT_CLEANUP_INTERVAL = Duration.ofMinutes(10);

    public ViewOnceProperties {
        markTtl = positive(markTtl) ? markTtl : DEFAULT_MARK_TTL;
        cleanupInterval = positive(cleanupInterval) ? cleanupInterval : DEFAULT_CLEANUP_INTERVAL;
    }

    public static ViewOnceProperties defaults() {
        return new ViewOnceProperties(false, null, null);
    }

    private static boolean positive(Duration value) {
        return value != null && !value.isZero() && !value.isNegative();
    }
}
