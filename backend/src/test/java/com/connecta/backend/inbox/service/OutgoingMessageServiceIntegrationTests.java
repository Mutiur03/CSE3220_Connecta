package com.connecta.backend.inbox.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.repository.ConversationParticipantRepository;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.inbox.repository.ParticipantRepository;
import com.connecta.backend.meta.service.MessagingWindowClosedException;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.repository.MembershipRepository;
import com.connecta.backend.org.repository.OrganizationRepository;
import com.connecta.backend.support.InboxFixtures;
import com.connecta.backend.support.RandomJwtSecret;
import com.connecta.backend.support.SharedPostgres;
import com.connecta.backend.support.StubChannelClients;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.repository.RoleRepository;
import com.connecta.backend.user.repository.UserRepository;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The real Spring proxies around {@link OutgoingMessageService} on PostgreSQL: the request stores a QUEUED row inside
 * one transaction and never calls Meta, a refusal stores nothing. A mock-based test cannot prove this, because
 * {@code @Transactional} only takes effect through the proxy.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false"})
@Import({TestClock.class, StubChannelClients.class, OutgoingMessageServiceIntegrationTests.RecorderProbe.class})
@ContextConfiguration(initializers = RandomJwtSecret.class)
class OutgoingMessageServiceIntegrationTests extends SharedPostgres {

    /** Observes the events the recorder publishes while its own transaction is open. */
    @TestConfiguration(proxyBeanMethods = false)
    static class RecorderProbe {

        final List<Boolean> transactionDuringRecord = new ArrayList<>();

        @EventListener
        void onQueued(OutboundMessageQueued event) {
            transactionDuringRecord.add(TransactionSynchronizationManager.isActualTransactionActive());
        }
    }

    @Autowired
    OutgoingMessageService service;

    @Autowired
    StubChannelClients meta;

    @Autowired
    RecorderProbe probe;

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

    @BeforeEach
    void clean() {
        meta.reset();
        probe.transactionDuringRecord.clear();
    }

    private InboxFixtures fixtures() {
        return new InboxFixtures(users, roles, organizations, memberships, participants, conversations, links,
                messages);
    }

    @Test
    void theReplyIsStoredQueuedInsideOneTransactionAndMetaIsNotCalled() {
        InboxFixtures fixtures = fixtures();
        User agent = fixtures.user(Roles.AGENT);
        Organization acme = fixtures.organization("Acme");
        fixtures.join(acme, agent, Roles.AGENT);
        Conversation conversation = fixtures.conversation(acme, Channel.MESSENGER, "Ann", "Hi", TestClock.NOW);

        MessageResponse sent = service.send(agent.getId().toString(), acme.getId(), conversation.getId(), "hello");

        assertEquals(MessageStatus.QUEUED, sent.status());
        assertEquals(0, meta.sends());
        assertEquals(List.of(true), probe.transactionDuringRecord);
        Message stored = messages.findById(sent.id()).orElseThrow();
        assertEquals(MessageStatus.QUEUED, stored.getStatus());
        assertNull(stored.getExternalMessageId());
        assertEquals(TestClock.NOW, stored.getNextAttemptAt());
        assertEquals(0, stored.getAttempts());
    }

    @Test
    void theSameClientMessageIdStoresOneReplyAndQueuesItOnce() {
        InboxFixtures fixtures = fixtures();
        User agent = fixtures.user(Roles.AGENT);
        Organization acme = fixtures.organization("Acme");
        fixtures.join(acme, agent, Roles.AGENT);
        Conversation conversation = fixtures.conversation(acme, Channel.MESSENGER, "Ann", "Hi", TestClock.NOW);
        String clientId = "it-" + java.util.UUID.randomUUID();

        MessageResponse first = service.send(agent.getId().toString(), acme.getId(), conversation.getId(), "hello",
                clientId);
        MessageResponse second = service.send(agent.getId().toString(), acme.getId(), conversation.getId(), "hello",
                clientId);

        assertEquals(first.id(), second.id());
        assertEquals(1, messages.findAll().stream().filter(m -> clientId.equals(m.getClientMessageId())).count());
        assertEquals(List.of(true), probe.transactionDuringRecord);
    }

    @Test
    void twoSendsWithOneClientMessageIdAtTheSameMomentStoreOneReply() throws Exception {
        InboxFixtures fixtures = fixtures();
        User agent = fixtures.user(Roles.AGENT);
        Organization acme = fixtures.organization("Acme");
        fixtures.join(acme, agent, Roles.AGENT);
        Conversation conversation = fixtures.conversation(acme, Channel.MESSENGER, "Ann", "Hi", TestClock.NOW);
        String clientId = "race-" + java.util.UUID.randomUUID();
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        java.util.function.Supplier<java.util.concurrent.CompletableFuture<MessageResponse>> attempt = () ->
                java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    try {
                        go.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return service.send(agent.getId().toString(), acme.getId(), conversation.getId(), "hello",
                            clientId);
                });
        var a = attempt.get();
        var b = attempt.get();
        go.countDown();

        assertEquals(a.get(20, java.util.concurrent.TimeUnit.SECONDS).id(),
                b.get(20, java.util.concurrent.TimeUnit.SECONDS).id());
        assertEquals(1, messages.findAll().stream().filter(m -> clientId.equals(m.getClientMessageId())).count());
    }

    @Test
    void aClientMessageIdOfAnotherSenderIsRefusedAndStoresNothing() {
        InboxFixtures fixtures = fixtures();
        User agent = fixtures.user(Roles.AGENT);
        User colleague = fixtures.user(Roles.AGENT);
        Organization acme = fixtures.organization("Acme");
        fixtures.join(acme, agent, Roles.AGENT);
        fixtures.join(acme, colleague, Roles.AGENT);
        Conversation conversation = fixtures.conversation(acme, Channel.MESSENGER, "Ann", "Hi", TestClock.NOW);
        String clientId = "mine-" + java.util.UUID.randomUUID();
        service.send(agent.getId().toString(), acme.getId(), conversation.getId(), "hello", clientId);

        assertThrows(ClientMessageIdReusedException.class, () -> service.send(colleague.getId().toString(),
                acme.getId(), conversation.getId(), "other", clientId));

        assertEquals(1, messages.findAll().stream().filter(m -> clientId.equals(m.getClientMessageId())).count());
    }

    @Test
    void aClosedReplyWindowCallsNoChannelAndStoresNothing() {
        InboxFixtures fixtures = fixtures();
        User agent = fixtures.user(Roles.AGENT);
        Organization acme = fixtures.organization("Acme");
        fixtures.join(acme, agent, Roles.AGENT);
        Conversation conversation = fixtures.conversation(acme, Channel.MESSENGER, "Ann", "Hi",
                TestClock.NOW.minus(Duration.ofDays(8)));
        long messagesBefore = messages.count();

        assertThrows(MessagingWindowClosedException.class,
                () -> service.send(agent.getId().toString(), acme.getId(), conversation.getId(), "hello"));

        assertEquals(0, meta.sends());
        assertEquals(messagesBefore, messages.count());
        assertTrue(probe.transactionDuringRecord.isEmpty());
    }
}
