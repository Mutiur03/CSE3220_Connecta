package com.connecta.backend.meta.service;

import com.connecta.backend.inbox.domain.Channel;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * The messaging meters in one place, so every tag value is a member of a small enum and none is ever free text,
 * an id, a token or a Graph error message. Meters: {@code messaging.send}, {@code meta.sync.runs},
 * {@code meta.sync.accounts}, {@code meta.sync.duration}, {@code meta.history.import},
 * {@code meta.history.import.duration}, {@code meta.token.refresh}, {@code meta.subscription.check} and
 * {@code meta.graph.backoff}. Webhook meters stay in the webhook classes.
 */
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

    /** How a send ended. */
    public enum SendOutcome {
        SENT, WINDOW_CLOSED, THROTTLED, TOKEN_REJECTED, FAILED, UNKNOWN;

        /** Maps a send failure by its type only; the message is never read. */
        static SendOutcome of(RuntimeException failure) {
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

    enum SyncRun { COMPLETED, PAUSED, FAILED }

    enum SyncAccount { SYNCED, SKIPPED, BACKED_OFF, FAILED }

    enum ImportKind { FULL, SYNC }

    enum ImportResult { COMPLETED, MISSING, THROTTLED, IN_PROGRESS, PERMISSION, FAILED }

    enum TokenRefresh { REFRESHED, INVALID, ERROR }

    enum SubscriptionCheck { HEALTHY, RESUBSCRIBED, INVALID, FAILED }

    private final MeterRegistry meters;

    void send(Channel channel, SendOutcome outcome) {
        meters.counter(SEND, "channel", lower(channel), "outcome", lower(outcome)).increment();
    }

    void syncRun(SyncRun result, Duration took) {
        meters.counter(SYNC_RUNS, "result", lower(result)).increment();
        Timer.builder(SYNC_DURATION).register(meters).record(took);
    }

    void syncAccount(SyncAccount result) {
        meters.counter(SYNC_ACCOUNTS, "result", lower(result)).increment();
    }

    void historyImport(ImportKind kind, ImportResult result, Duration took) {
        meters.counter(IMPORT, "kind", lower(kind), "result", lower(result)).increment();
        Timer.builder(IMPORT_DURATION).tag("kind", lower(kind)).register(meters).record(took);
    }

    void tokenRefresh(TokenRefresh result) {
        meters.counter(TOKEN_REFRESH, "result", lower(result)).increment();
    }

    void subscriptionCheck(SubscriptionCheck result) {
        meters.counter(SUBSCRIPTION_CHECK, "result", lower(result)).increment();
    }

    void backoff(GraphThrottledException.Scope scope) {
        meters.counter(BACKOFF, "scope", lower(scope)).increment();
    }

    private static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }
}
