package com.connecta.backend.meta.service;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.connecta.backend.config.WebhookQueueConfig;
import com.connecta.backend.meta.domain.MetaWebhookEvent;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.repository.MetaWebhookEventRepository;
import com.connecta.backend.support.RandomJwtSecret;
import com.connecta.backend.support.SharedPostgres;
import com.connecta.backend.support.TestClock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.rabbitmq.RabbitMQContainer;

/**
 * The hybrid queue against a real RabbitMQ and PostgreSQL: a published event id reaches the consumer and the stored
 * event is processed, and the sweeper publishes again an event whose message never reached the broker. The events
 * name a Page no organization connected, so processing routes nothing and only the event state changes. Skipped
 * without Docker.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false"})
@Import(TestClock.class)
@ContextConfiguration(initializers = RandomJwtSecret.class)
class WebhookEventBrokerIntegrationTests extends SharedPostgres {

    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final String UNROUTED = "{\"object\":\"page\",\"entry\":[{\"id\":\"page-nobody-connected\"}]}";

    private static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4-alpine");

    static {
        if (DockerClientFactory.instance().isDockerAvailable()) {
            RABBIT.start();
        }
    }

    @DynamicPropertySource
    static void broker(DynamicPropertyRegistry registry) {
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
        registry.add("spring.rabbitmq.connection-timeout", () -> "5s");
        registry.add("spring.rabbitmq.listener.simple.auto-startup", () -> "true");
    }

    @Autowired
    MetaWebhookEventRepository events;

    @Autowired
    WebhookEventPublisher publisher;

    @Autowired
    WebhookEventSweeper sweeper;

    @Autowired
    AmqpAdmin admin;

    private UUID storedEvent(Instant receivedAt) {
        return events.saveAndFlush(new MetaWebhookEvent(WebhookObject.PAGE, UNROUTED, receivedAt)).getId();
    }

    private MetaWebhookEvent reload(UUID id) {
        return events.findById(id).orElseThrow();
    }

    @Test
    void thePublishedEventIdReachesTheConsumerAndTheStoredEventIsProcessed() {
        UUID id = storedEvent(Instant.parse("2005-01-01T00:00:00Z"));

        assertTrue(publisher.publish(id));

        await().atMost(WAIT).untilAsserted(() -> assertNotNull(reload(id).getProcessedAt()));
        assertEquals(1, reload(id).getAttempts());
    }

    @Test
    void theSweeperPublishesAgainAnEventWhoseMessageNeverReachedTheBroker() {
        UUID id = storedEvent(Instant.parse("2005-02-01T00:00:00Z"));
        assertNull(reload(id).getProcessedAt());

        assertTrue(sweeper.republishStale() >= 1);

        await().atMost(WAIT).untilAsserted(() -> assertNotNull(reload(id).getProcessedAt()));
    }

    @Test
    void aDuplicateMessageForAnEventThatIsDoneIsHarmless() {
        UUID id = storedEvent(Instant.parse("2005-03-01T00:00:00Z"));
        publisher.publish(id);
        await().atMost(WAIT).untilAsserted(() -> assertNotNull(reload(id).getProcessedAt()));

        publisher.publish(id);

        await().atMost(WAIT).untilAsserted(() -> assertEquals(0, queueDepth()));
        assertEquals(1, reload(id).getAttempts());
    }

    @Test
    void theQueueIsDeclaredOnTheBroker() {
        var properties = admin.getQueueProperties(WebhookQueueConfig.WEBHOOK_EVENTS_QUEUE);

        assertNotNull(properties);
    }

    private int queueDepth() {
        var properties = admin.getQueueProperties(WebhookQueueConfig.WEBHOOK_EVENTS_QUEUE);
        return properties == null ? -1 : ((Number) properties.get("QUEUE_MESSAGE_COUNT")).intValue();
    }
}
