package com.connecta.backend.inbox.service;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.connecta.backend.config.OutboundQueues;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.repository.ConversationParticipantRepository;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.inbox.repository.ParticipantRepository;
import com.connecta.backend.meta.service.ChannelDeliveryUnknownException;
import com.connecta.backend.meta.service.ChannelThrottledException;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.repository.MembershipRepository;
import com.connecta.backend.org.repository.OrganizationRepository;
import com.connecta.backend.support.InboxFixtures;
import com.connecta.backend.support.MutableClock;
import com.connecta.backend.support.RandomJwtSecret;
import com.connecta.backend.support.SharedPostgres;
import com.connecta.backend.support.StubChannelClients;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.repository.RoleRepository;
import com.connecta.backend.user.repository.UserRepository;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.rabbitmq.RabbitMQContainer;

/**
 * The outbound queue against a real RabbitMQ and PostgreSQL, with Meta replaced by a stub: a reply sent through the
 * service is queued, published after the commit, consumed and marked SENT; replies of one conversation leave in the
 * order they were queued, also when the broker delivers a later one first; a throttle delays the send and does not
 * fail it; an unknown outcome is sent once and never again; a reply whose publish never happened (a crash between
 * commit and publish) is found by the sweeper. The clock is moved by hand. Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false"})
@Import({StubChannelClients.class, OutboundMessageBrokerIntegrationTests.HandClock.class})
@ContextConfiguration(initializers = RandomJwtSecret.class)
class OutboundMessageBrokerIntegrationTests extends SharedPostgres {

    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final int REPLIES_IN_A_ROW = 12;

    private static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4-alpine");

    static {
        if (DockerClientFactory.instance().isDockerAvailable()) {
            RABBIT.start();
        }
    }

    /** The clock of this context: starts at the fixed test instant and only moves when a test advances it. */
    @TestConfiguration(proxyBeanMethods = false)
    static class HandClock {

        static final MutableClock CLOCK = new MutableClock(TestClock.NOW);

        @Bean
        @Primary
        Clock handClock() {
            return CLOCK;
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
    OutgoingMessageService service;

    @Autowired
    OutboundMessagePublisher publisher;

    @Autowired
    OutboundMessageSweeper sweeper;

    @Autowired
    OutboundMessageConsumer consumer;

    @Autowired
    OutboundQueues queues;

    @Autowired
    AmqpAdmin admin;

    @Autowired
    StubChannelClients meta;

    @Autowired
    UserRepository users;

    @Autowired
    RoleRepository roles;

    @Autowired
    OrganizationRepository organizations;

    @Autowired
    MembershipRepository memberships;

    @Autowired
    ParticipantRepository participants;

    @Autowired
    ConversationRepository conversations;

    @Autowired
    ConversationParticipantRepository links;

    @Autowired
    MessageRepository messages;

    private User agent;
    private Organization acme;
    private Conversation thread;

    @BeforeEach
    void freshConversation() {
        meta.reset();
        InboxFixtures fixtures = new InboxFixtures(users, roles, organizations, memberships, participants,
                conversations, links, messages);
        agent = fixtures.user(Roles.AGENT);
        acme = fixtures.organization("Acme");
        fixtures.join(acme, agent, Roles.AGENT);
        thread = fixtures.conversation(acme, Channel.MESSENGER, "Ann", "Hi", HandClock.CLOCK.instant());
    }

    private MessageResponse reply(String text) {
        return service.send(agent.getId().toString(), acme.getId(), thread.getId(), text);
    }

    private Message stored(UUID id) {
        return messages.findById(id).orElseThrow();
    }

    private List<String> sentTexts(List<String> mine) {
        return meta.texts().stream().filter(mine::contains).toList();
    }

    @Test
    void aReplyIsQueuedPublishedAfterTheCommitConsumedAndMarkedSent() {
        MessageResponse queued = reply("hello broker");

        assertEquals(MessageStatus.QUEUED, queued.status());
        await().atMost(WAIT).untilAsserted(() -> assertEquals(MessageStatus.SENT, stored(queued.id()).getStatus()));
        Message sent = stored(queued.id());
        assertNotNull(sent.getExternalMessageId());
        assertEquals(1, sent.getAttempts());
        assertEquals(List.of("hello broker"), sentTexts(List.of("hello broker")));
    }

    @Test
    void theRepliesOfOneConversationAreSentInTheOrderTheyWereQueued() {
        Instant base = HandClock.CLOCK.instant().minusSeconds(600);
        List<String> bodies = new ArrayList<>();
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < REPLIES_IN_A_ROW; i++) {
            String body = "ordered " + thread.getId() + " #" + i;
            bodies.add(body);
            ids.add(messages.saveAndFlush(Message.queuedOutbound(thread, agent, body, base.plusSeconds(i))).getId());
        }

        ids.forEach(id -> publisher.publish(id, thread.getId()));

        await().atMost(WAIT).untilAsserted(() -> assertEquals(bodies, sentTexts(bodies)));
        ids.forEach(id -> assertEquals(MessageStatus.SENT, stored(id).getStatus()));
    }

    @Test
    void aReplyTheBrokerDeliversAheadOfAnEarlierOneWaitsAndGoesOutAfterItOnceTheSweeperPublishesItAgain() {
        Instant base = HandClock.CLOCK.instant().minusSeconds(600);
        String firstBody = "first " + thread.getId();
        String secondBody = "second " + thread.getId();
        Message first = messages.saveAndFlush(Message.queuedOutbound(thread, agent, firstBody, base));
        Message second = messages.saveAndFlush(Message.queuedOutbound(thread, agent, secondBody, base.plusSeconds(1)));

        publisher.publish(second.getId(), thread.getId());
        await().atMost(WAIT).untilAsserted(() -> assertEquals(0, queueDepth()));
        assertEquals(MessageStatus.QUEUED, stored(second.getId()).getStatus());
        assertTrue(sentTexts(List.of(secondBody)).isEmpty(), "the later reply must not overtake the earlier one");

        publisher.publish(first.getId(), thread.getId());
        await().atMost(WAIT).untilAsserted(() -> assertEquals(MessageStatus.SENT, stored(first.getId()).getStatus()));
        sweeper.republishStale();

        await().atMost(WAIT).untilAsserted(
                () -> assertEquals(List.of(firstBody, secondBody), sentTexts(List.of(firstBody, secondBody))));
    }

    @Test
    void aThrottleDelaysTheSendAndDoesNotFailIt() {
        meta.failSendOf("throttled " + thread.getId(),
                new ChannelThrottledException(Duration.ofSeconds(30), new IOException("throttled")));
        MessageResponse queued = reply("throttled " + thread.getId());

        await().atMost(WAIT).untilAsserted(() -> {
            Message waiting = stored(queued.id());
            assertEquals(MessageStatus.QUEUED, waiting.getStatus());
            assertEquals(1, waiting.getAttempts());
            assertEquals(HandClock.CLOCK.instant().plusSeconds(30), waiting.getNextAttemptAt());
        });
        sweeper.republishStale();
        assertEquals(MessageStatus.QUEUED, stored(queued.id()).getStatus(), "not due yet: still waiting");

        HandClock.CLOCK.advance(Duration.ofSeconds(30).plus(Duration.ofMinutes(1)));
        sweeper.republishStale();

        await().atMost(WAIT).untilAsserted(() -> assertEquals(MessageStatus.SENT, stored(queued.id()).getStatus()));
        assertEquals(2, stored(queued.id()).getAttempts());
        assertEquals(2, sentTexts(List.of("throttled " + thread.getId())).size());
    }

    @Test
    void anUnknownOutcomeIsSentOnceAndNeverRetried() {
        String body = "unknown " + thread.getId();
        meta.failSendOf(body, new ChannelDeliveryUnknownException(new IOException("read timed out")));
        MessageResponse queued = reply(body);

        await().atMost(WAIT).untilAsserted(
                () -> assertEquals(MessageStatus.UNCERTAIN, stored(queued.id()).getStatus()));
        HandClock.CLOCK.advance(Duration.ofHours(1));
        sweeper.expireStuck();
        sweeper.republishStale();

        assertFalse(consumer.handle(queued.id()), "an UNCERTAIN reply is never claimed again");
        assertEquals(MessageStatus.UNCERTAIN, stored(queued.id()).getStatus());
        assertEquals(1, sentTexts(List.of(body)).size());
    }

    @Test
    void aReplyWhosePublishNeverHappenedIsFoundByTheSweeperAndSent() {
        Instant old = HandClock.CLOCK.instant().minusSeconds(600);
        String body = "lost publish " + thread.getId();
        Message lost = messages.saveAndFlush(Message.queuedOutbound(thread, agent, body, old));

        assertTrue(sweeper.republishStale() >= 1);

        await().atMost(WAIT).untilAsserted(() -> assertEquals(MessageStatus.SENT, stored(lost.getId()).getStatus()));
        assertEquals(List.of(body), sentTexts(List.of(body)));
    }

    @Test
    void everyShardQueueIsDeclaredOnTheBroker() {
        for (String queue : queues.names()) {
            assertNotNull(admin.getQueueProperties(queue), queue);
        }
    }

    private int queueDepth() {
        var properties = admin.getQueueProperties(queues.queueFor(thread.getId()));
        return properties == null ? -1 : ((Number) properties.get("QUEUE_MESSAGE_COUNT")).intValue();
    }
}
