package com.connecta.backend.meta.service.webhook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.service.channel.exception.ChannelDeliveryUnknownException;
import com.connecta.backend.meta.service.channel.exception.ChannelSendFailedException;
import com.connecta.backend.meta.service.channel.exception.ChannelThrottledException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.channel.exception.MessagingWindowClosedException;
import com.connecta.backend.meta.service.graph.exception.GraphThrottledException;
import com.connecta.backend.meta.service.webhook.MessagingMetrics.SendOutcome;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MessagingMetricsTests {
    private static final Set<String> BOUNDED_VALUES = Set.of("messenger", "instagram", "sent", "window_closed",
            "throttled", "token_rejected", "failed", "unknown", "completed", "paused", "synced", "skipped",
            "backed_off", "full", "sync", "missing", "in_progress", "permission", "refreshed", "invalid", "error",
            "healthy", "resubscribed", "app", "account");

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final MessagingMetrics metrics = new MessagingMetrics(meters);

    @Test
    void aSendFailureMapsToAnOutcomeByTypeAlone() {
        assertEquals(SendOutcome.WINDOW_CLOSED, SendOutcome.of(new MessagingWindowClosedException()));
        assertEquals(SendOutcome.THROTTLED, SendOutcome.of(new ChannelThrottledException(null, null)));
        assertEquals(SendOutcome.TOKEN_REJECTED, SendOutcome.of(new ChannelTokenExpiredException()));
        assertEquals(SendOutcome.UNKNOWN, SendOutcome.of(new ChannelDeliveryUnknownException(null)));
        assertEquals(SendOutcome.FAILED, SendOutcome.of(new ChannelSendFailedException("secret-token-123")));
        assertEquals(SendOutcome.FAILED, SendOutcome.of(new IllegalStateException("anything")));
    }

    @Test
    void everyTagValueComesFromTheBoundedSets() {
        for (Channel channel : Channel.values()) {
            for (SendOutcome outcome : SendOutcome.values()) {
                metrics.send(channel, outcome);
            }
        }
        for (MessagingMetrics.SyncRun run : MessagingMetrics.SyncRun.values()) {
            metrics.syncRun(run, Duration.ofSeconds(1));
        }
        for (MessagingMetrics.SyncAccount account : MessagingMetrics.SyncAccount.values()) {
            metrics.syncAccount(account);
        }
        for (MessagingMetrics.ImportKind kind : MessagingMetrics.ImportKind.values()) {
            for (MessagingMetrics.ImportResult result : MessagingMetrics.ImportResult.values()) {
                metrics.historyImport(kind, result, Duration.ofSeconds(1));
            }
        }
        for (MessagingMetrics.TokenRefresh result : MessagingMetrics.TokenRefresh.values()) {
            metrics.tokenRefresh(result);
        }
        for (MessagingMetrics.SubscriptionCheck result : MessagingMetrics.SubscriptionCheck.values()) {
            metrics.subscriptionCheck(result);
        }
        for (GraphThrottledException.Scope scope : GraphThrottledException.Scope.values()) {
            metrics.backoff(scope);
        }

        for (Meter meter : meters.getMeters()) {
            meter.getId().getTags().forEach(tag -> assertTrue(BOUNDED_VALUES.contains(tag.getValue()),
                    meter.getId().getName() + " tag " + tag.getKey() + "=" + tag.getValue()));
        }
    }

    @Test
    void aSyncRunRecordsItsDuration() {
        metrics.syncRun(MessagingMetrics.SyncRun.COMPLETED, Duration.ofSeconds(3));

        assertEquals(3, meters.get("meta.sync.duration").timer().totalTime(java.util.concurrent.TimeUnit.SECONDS));
    }
}
