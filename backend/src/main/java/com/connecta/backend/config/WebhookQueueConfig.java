package com.connecta.backend.config;

import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WebhookQueueConfig {
    public static final String WEBHOOK_EVENTS_QUEUE = "meta.webhook.events";

    @Bean
    Queue webhookEventsQueue() {
        return QueueBuilder.durable(WEBHOOK_EVENTS_QUEUE).quorum().build();
    }
}
