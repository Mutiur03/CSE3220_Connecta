package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.meta.history-import")
public record HistoryImportProperties(Boolean enabled, int maxConversations, int messagesPerConversation,
        int maxMessages, int pageSize, Duration requestTimeout, int workerThreads, int queueCapacity,
        int maxGraphPages) {
    public static final int UNLIMITED = Integer.MAX_VALUE;
    static final int DEFAULT_MESSAGES_PER_CONVERSATION = 50;
    static final int DEFAULT_PAGE_SIZE = 5;
    static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(15);
    static final int DEFAULT_WORKER_THREADS = 2;
    static final int DEFAULT_QUEUE_CAPACITY = 100;
    static final int DEFAULT_MAX_GRAPH_PAGES = 100_000;

    public HistoryImportProperties {
        enabled = enabled == null || enabled;
        maxConversations = maxConversations > 0 ? maxConversations : UNLIMITED;
        messagesPerConversation = messagesPerConversation > 0 ? messagesPerConversation
                : DEFAULT_MESSAGES_PER_CONVERSATION;
        maxMessages = maxMessages > 0 ? maxMessages : UNLIMITED;
        pageSize = pageSize > 0 ? pageSize : DEFAULT_PAGE_SIZE;
        requestTimeout = requestTimeout != null && !requestTimeout.isZero() && !requestTimeout.isNegative()
                ? requestTimeout : DEFAULT_TIMEOUT;
        workerThreads = workerThreads > 0 ? workerThreads : DEFAULT_WORKER_THREADS;
        queueCapacity = queueCapacity > 0 ? queueCapacity : DEFAULT_QUEUE_CAPACITY;
        maxGraphPages = maxGraphPages > 0 ? maxGraphPages : DEFAULT_MAX_GRAPH_PAGES;
    }

    public static HistoryImportProperties defaults() {
        return new HistoryImportProperties(null, 0, 0, 0, 0, null, 0, 0, 0);
    }
}
