package com.connecta.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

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
