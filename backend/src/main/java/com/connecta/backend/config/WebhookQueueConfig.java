package com.connecta.backend.config;

import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The broker topology for inbound Meta webhook events: one durable quorum queue on the default exchange. A message
 * is only the id of a stored event, so losing the queue loses nothing (the sweeper publishes pending events again).
 */
@Configuration
public class WebhookQueueConfig {

    public static final String WEBHOOK_EVENTS_QUEUE = "meta.webhook.events";

    @Bean
    Queue webhookEventsQueue() {
        return QueueBuilder.durable(WEBHOOK_EVENTS_QUEUE).quorum().build();
    }
}
