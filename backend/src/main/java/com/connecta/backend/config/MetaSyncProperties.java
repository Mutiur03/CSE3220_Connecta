package com.connecta.backend.config;

import com.connecta.backend.meta.service.history.HistoryBounds;
import java.time.Duration;
import java.time.Instant;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.meta.sync")
public record MetaSyncProperties(Boolean enabled, Duration interval, int maxConversations,
        int messagesPerConversation, Duration overlap, Duration firstWindow, int parallelism,
        Duration accountBudget) {
    static final Duration DEFAULT_INTERVAL = Duration.ofMinutes(10);
    static final int DEFAULT_MAX_CONVERSATIONS = 1000;
    static final int DEFAULT_MESSAGES_PER_CONVERSATION = 200;
    static final Duration DEFAULT_OVERLAP = Duration.ofMinutes(15);
    static final Duration DEFAULT_FIRST_WINDOW = Duration.ofDays(1);
    static final int DEFAULT_PARALLELISM = 4;
    static final Duration DEFAULT_ACCOUNT_BUDGET = Duration.ofMinutes(2);

    public MetaSyncProperties {
        enabled = enabled == null || enabled;
        interval = interval != null && !interval.isZero() && !interval.isNegative() ? interval : DEFAULT_INTERVAL;
        maxConversations = maxConversations > 0 ? maxConversations : DEFAULT_MAX_CONVERSATIONS;
        messagesPerConversation = messagesPerConversation > 0 ? messagesPerConversation
                : DEFAULT_MESSAGES_PER_CONVERSATION;
        overlap = positive(overlap) ? overlap : DEFAULT_OVERLAP;
        firstWindow = positive(firstWindow) ? firstWindow : DEFAULT_FIRST_WINDOW;
        parallelism = parallelism > 0 ? parallelism : DEFAULT_PARALLELISM;
        accountBudget = positive(accountBudget) ? accountBudget : DEFAULT_ACCOUNT_BUDGET;
    }

    private static boolean positive(Duration value) {
        return value != null && !value.isZero() && !value.isNegative();
    }

    public static MetaSyncProperties defaults() {
        return new MetaSyncProperties(null, null, 0, 0, null, null, 0, null);
    }

    public Instant since(Instant lastSyncedAt, Instant now) {
        return lastSyncedAt != null ? lastSyncedAt.minus(overlap) : now.minus(firstWindow);
    }

    public HistoryBounds bounds(Instant since) {
        return new HistoryBounds(maxConversations, messagesPerConversation,
                maxConversations * messagesPerConversation, since);
    }
}
