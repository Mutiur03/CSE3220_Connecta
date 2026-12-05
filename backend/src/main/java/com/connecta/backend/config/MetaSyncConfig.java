package com.connecta.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class MetaSyncConfig {
    public static final String EXECUTOR = "metaSyncExecutor";

    private static final int SHUTDOWN_TIMEOUT_SECONDS = 10;

    @Bean(EXECUTOR)
    ThreadPoolTaskExecutor metaSyncExecutor(MetaSyncProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("meta-sync-");
        executor.setCorePoolSize(properties.parallelism());
        executor.setMaxPoolSize(properties.parallelism());
        executor.setQueueCapacity(0);
        executor.setAwaitTerminationSeconds(SHUTDOWN_TIMEOUT_SECONDS);
        return executor;
    }
}
