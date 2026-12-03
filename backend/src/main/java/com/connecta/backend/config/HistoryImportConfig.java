package com.connecta.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * The history import pool: app.meta.history-import.worker-threads imports at once, one job per account, and up to
 * queue-capacity waiting. A job that finds the queue full is dropped; the account stays unimported and the startup
 * catch-up retries it. A Spring-managed executor, so it is shut down with the context and Boot can expose its
 * metrics.
 */
@Configuration
public class HistoryImportConfig {

    public static final String EXECUTOR = "historyImportExecutor";

    @Bean(EXECUTOR)
    ThreadPoolTaskExecutor historyImportExecutor(HistoryImportProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("history-import-");
        executor.setCorePoolSize(properties.workerThreads());
        executor.setMaxPoolSize(properties.workerThreads());
        executor.setQueueCapacity(properties.queueCapacity());
        executor.setDaemon(true);
        return executor;
    }
}
