package com.connecta.backend.config;

import com.connecta.backend.inbox.service.outbound.OutboundMessageConsumer;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.amqp.autoconfigure.RabbitProperties;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.annotation.RabbitListenerConfigurer;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistrar;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerEndpoint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class OutboundQueueConfig implements RabbitListenerConfigurer {
    private static final String SINGLE_CONSUMER = "1-1";

    private final OutboundQueues queues;
    private final OutboundMessageConsumer consumer;
    private final RabbitProperties rabbit;

    @Bean
    Declarables outboundQueueDeclarations() {
        return new Declarables(queues.names().stream().map(OutboundQueueConfig::declare).toList());
    }

    @Override
    public void configureRabbitListeners(RabbitListenerEndpointRegistrar registrar) {
        queues.names().forEach(queue -> {
            SimpleRabbitListenerEndpoint endpoint = new SimpleRabbitListenerEndpoint();
            endpoint.setId(queue);
            endpoint.setQueueNames(queue);
            endpoint.setConcurrency(SINGLE_CONSUMER);
            endpoint.setAutoStartup(rabbit.getListener().getSimple().isAutoStartup());
            endpoint.setMessageListener(message -> consumer.onMessage(new String(message.getBody(),
                    StandardCharsets.UTF_8)));
            registrar.registerEndpoint(endpoint);
        });
    }

    private static Queue declare(String name) {
        return QueueBuilder.durable(name).quorum().build();
    }
}
