package com.connecta.backend.meta.service.history;

import com.connecta.backend.config.HistoryImportProperties;
import java.time.Instant;

public record HistoryBounds(int maxConversations, int messagesPerConversation, int maxMessages, Instant since) {
    public HistoryBounds(int maxConversations, int messagesPerConversation, int maxMessages) {
        this(maxConversations, messagesPerConversation, maxMessages, null);
    }

    public static HistoryBounds of(HistoryImportProperties limits) {
        return new HistoryBounds(limits.maxConversations(), limits.messagesPerConversation(), limits.maxMessages());
    }
}
