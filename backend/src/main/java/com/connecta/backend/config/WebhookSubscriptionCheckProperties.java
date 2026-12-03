package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The scheduled check of Meta webhook subscriptions (app.meta.subscription-check.*): every connected Page and
 * Instagram account is checked at startup and every interval, and resubscribed when Meta no longer sends its
 * messages. A blank or non-positive interval falls back to the default.
 *
 * @param enabled false turns the check off; null means on
 * @param interval time between runs, also the delay before the first scheduled one
 */
@ConfigurationProperties(prefix = "app.meta.subscription-check")
public record WebhookSubscriptionCheckProperties(Boolean enabled, Duration interval) {

    static final Duration DEFAULT_INTERVAL = Duration.ofHours(6);

    public WebhookSubscriptionCheckProperties {
        enabled = enabled == null || enabled;
        interval = interval != null && !interval.isZero() && !interval.isNegative() ? interval : DEFAULT_INTERVAL;
    }

    /** All defaults, for tests. */
    public static WebhookSubscriptionCheckProperties defaults() {
        return new WebhookSubscriptionCheckProperties(null, null);
    }
}
