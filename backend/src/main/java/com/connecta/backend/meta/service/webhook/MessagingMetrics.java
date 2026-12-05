package com.connecta.backend.meta.service.webhook;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.service.channel.exception.ChannelDeliveryUnknownException;
import com.connecta.backend.meta.service.channel.exception.ChannelThrottledException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.channel.exception.MessagingWindowClosedException;
import com.connecta.backend.meta.service.graph.exception.GraphThrottledException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class MessagingMetrics {
    static final String SEND = "messaging.send";
    static final String SYNC_RUNS = "meta.sync.runs";
    static final String SYNC_ACCOUNTS = "meta.sync.accounts";
    static final String SYNC_DURATION = "meta.sync.duration";
    static final String IMPORT = "meta.history.import";
    static final String IMPORT_DURATION = "meta.history.import.duration";
    static final String TOKEN_REFRESH = "meta.token.refresh";
    static final String SUBSCRIPTION_CHECK = "meta.subscription.check";
    static final String BACKOFF = "meta.graph.backoff";

    public enum SendOutcome {
        SENT, WINDOW_CLOSED, THROTTLED, TOKEN_REJECTED, FAILED, UNKNOWN;

        public static SendOutcome of(RuntimeException failure) {
            if (failure instanceof MessagingWindowClosedException) {
                return WINDOW_CLOSED;
            }
            if (failure instanceof ChannelThrottledException) {
                return THROTTLED;
            }
            if (failure instanceof ChannelTokenExpiredException) {
                return TOKEN_REJECTED;
            }
            if (failure instanceof ChannelDeliveryUnknownException) {
                return UNKNOWN;
            }
            return FAILED;
        }
    }

    public enum SyncRun { COMPLETED, PAUSED, FAILED }

    public enum SyncAccount { SYNCED, SKIPPED, BACKED_OFF, FAILED }

    public enum ImportKind { FULL, SYNC }

    public enum ImportResult { COMPLETED, MISSING, THROTTLED, IN_PROGRESS, PERMISSION, FAILED }

    public enum TokenRefresh { REFRESHED, INVALID, ERROR }

    enum SubscriptionCheck { HEALTHY, RESUBSCRIBED, INVALID, FAILED }

    private final MeterRegistry meters;

    public void send(Channel channel, SendOutcome outcome) {
        meters.counter(SEND, "channel", lower(channel), "outcome", lower(outcome)).increment();
    }

    public void syncRun(SyncRun result, Duration took) {
        meters.counter(SYNC_RUNS, "result", lower(result)).increment();
        Timer.builder(SYNC_DURATION).register(meters).record(took);
    }

    public void syncAccount(SyncAccount result) {
        meters.counter(SYNC_ACCOUNTS, "result", lower(result)).increment();
    }

    public void historyImport(ImportKind kind, ImportResult result, Duration took) {
        meters.counter(IMPORT, "kind", lower(kind), "result", lower(result)).increment();
        Timer.builder(IMPORT_DURATION).tag("kind", lower(kind)).register(meters).record(took);
    }

    public void tokenRefresh(TokenRefresh result) {
        meters.counter(TOKEN_REFRESH, "result", lower(result)).increment();
    }

    void subscriptionCheck(SubscriptionCheck result) {
        meters.counter(SUBSCRIPTION_CHECK, "result", lower(result)).increment();
    }

    public void backoff(GraphThrottledException.Scope scope) {
        meters.counter(BACKOFF, "scope", lower(scope)).increment();
    }

    private static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }
}
