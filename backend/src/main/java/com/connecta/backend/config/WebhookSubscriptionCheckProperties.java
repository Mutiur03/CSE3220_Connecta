package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.meta.subscription-check")
public record WebhookSubscriptionCheckProperties(Boolean enabled, Duration interval) {
    static final Duration DEFAULT_INTERVAL = Duration.ofHours(6);

    public WebhookSubscriptionCheckProperties {
        enabled = enabled == null || enabled;
        interval = interval != null && !interval.isZero() && !interval.isNegative() ? interval : DEFAULT_INTERVAL;
    }

    public static WebhookSubscriptionCheckProperties defaults() {
        return new WebhookSubscriptionCheckProperties(null, null);
    }
}
