package com.connecta.backend.meta.controller;

import com.connecta.backend.support.SharedPostgres;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.connecta.backend.config.MetaWebhookWorkerProperties;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.meta.domain.MetaWebhookEvent;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.repository.MetaConnectedPageRepository;
import com.connecta.backend.meta.repository.MetaProcessedMessageRepository;
import com.connecta.backend.meta.repository.MetaWebhookEventRepository;
import com.connecta.backend.inbox.service.MessageReceivedEvent;
import com.connecta.backend.inbox.service.MessageStatusChangedEvent;
import com.connecta.backend.meta.service.TokenCipher;
import com.connecta.backend.meta.service.WebhookEventProcessor;
import com.connecta.backend.meta.service.WebhookEventQueue;
import com.connecta.backend.meta.service.WebhookEventConsumer;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.repository.OrganizationRepository;
import com.connecta.backend.support.LockWaits;
import com.connecta.backend.support.MutableClock;
import com.connecta.backend.support.RandomJwtSecret;
import com.connecta.backend.support.TestClock;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;

/**
 * A signed webhook delivery, end to end on real PostgreSQL: stored and acknowledged, then processed by the consumer
 * (run by hand here): routed to the organization that connected the Page, recorded so a redelivery adds nothing,
 * ignored when no organization connected the Page, and retried entry by entry when one entry fails. Each test uses its
 * own Page id, so the shared database does not couple them. Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false"})
@AutoConfigureMockMvc
@Import(TestClock.class)
@ContextConfiguration(initializers = RandomJwtSecret.class)
@RecordApplicationEvents
class MetaWebhookProcessingIntegrationTests extends SharedPostgres {

    private static final String PATH = "/api/meta/webhooks";
    private static final String APP_SECRET = "test-app-secret";
    private static final int POISON_MID_LENGTH = 300;
    private static final long WAIT_SECONDS = 20;
    private static final long DRAIN_HORIZON_DAYS = 3650;
    private static final int DRAIN_LIMIT = 1000;

    @Autowired
    MockMvc mvc;

    @Autowired
    ApplicationEvents published;

    @Autowired
    OrganizationRepository organizations;

    @Autowired
    MetaConnectedPageRepository pages;

    @Autowired
    MetaWebhookEventRepository events;

    @Autowired
    MetaProcessedMessageRepository processed;

    @Autowired
    TokenCipher cipher;

    @Autowired
    WebhookEventConsumer consumer;

    @Autowired
    WebhookEventQueue queue;

    @Autowired
    WebhookEventProcessor processor;

    @Autowired
    MetaWebhookWorkerProperties workerProperties;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transactions;

    @Autowired
    EntityManager entityManager;

    private static String sign(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(APP_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String pagePayload(String pageId, String mid) {
        return "{\"object\":\"page\",\"entry\":[{\"id\":\"" + pageId + "\",\"messaging\":[{\"sender\":{\"id\":\"customer\"},"
                + "\"message\":{\"mid\":\"" + mid + "\",\"text\":\"Hello\"}}]}]}";
    }

    private static String payload(String... entries) {
        return "{\"object\":\"page\",\"entry\":[" + String.join(",", entries) + "]}";
    }

    private static String entry(String pageId, String mid) {
        return "{\"id\":\"" + pageId + "\",\"messaging\":[{\"sender\":{\"id\":\"customer\"},"
                + "\"message\":{\"mid\":\"" + mid + "\",\"text\":\"Hello\"}}]}";
    }

    /** A message id longer than its column, so storing it always fails: a poison entry. */
    private static String poisonMid() {
        return "poison-" + "x".repeat(POISON_MID_LENGTH);
    }

    private void deliver(String body) throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Hub-Signature-256", sign(body)))
                .andExpect(status().isOk());
    }

    private void drain() {
        drain(consumer, TestClock.NOW);
    }

    /**
     * Hands every pending event to the consumer once, as the broker would. An event tried within the retry
     * back-off before {@code now} is skipped by the consumer's claim, so a failing event runs once per clock reading.
     */
    private void drain(WebhookEventConsumer target, Instant now) {
        queue.stalePending(now.plus(Duration.ofDays(DRAIN_HORIZON_DAYS)), DRAIN_LIMIT).forEach(target::handle);
    }

    private WebhookEventConsumer consumerAt(MutableClock clock) {
        return new WebhookEventConsumer(queue, processor, workerProperties, json, clock, new SimpleMeterRegistry());
    }

    private MetaWebhookEvent storedEvent(String body) {
        return events.findAll().stream().filter(e -> e.getPayload().equals(body)).findFirst().orElseThrow();
    }

    private int messages(UUID organizationId, String mid) {
        return jdbc.queryForObject("select count(*) from messages where organization_id = ?"
                + " and external_message_id = ?", Integer.class, organizationId, mid);
    }

    private int processedRows(UUID organizationId, String mid) {
        return jdbc.queryForObject("select count(*) from meta_processed_messages where organization_id = ?"
                + " and external_message_id = ?", Integer.class, organizationId, mid);
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            if (!latch.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Never released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private Organization organization() {
        return organizations.saveAndFlush(new Organization("Org " + UUID.randomUUID(), "org-" + UUID.randomUUID()));
    }

    private void connectPage(Organization organization, String pageId) {
        MetaConnectedPage page = new MetaConnectedPage(organization, pageId);
        page.replace("Shop " + pageId, cipher.encrypt("page-token"), null, Instant.now());
        pages.saveAndFlush(page);
    }

    private List<MessageReceivedEvent> deliveredMessages() {
        return published.stream(MessageReceivedEvent.class).toList();
    }

    @Test
    void aSignedMessageForAConnectedPageIsDeliveredOnceToItsOrganization() throws Exception {
        Organization acme = organization();
        String pageId = "p" + UUID.randomUUID();
        connectPage(acme, pageId);
        String body = pagePayload(pageId, "mid-" + UUID.randomUUID());

        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Hub-Signature-256", sign(body)))
                .andExpect(status().isOk());
        drain();

        List<MessageReceivedEvent> delivered = deliveredMessages().stream()
                .filter(e -> e.organizationId().equals(acme.getId())).toList();
        assertEquals(1, delivered.size());
        assertEquals(acme.getId(), delivered.get(0).organizationId());
        assertTrue(delivered.get(0).newConversation());
        MetaWebhookEvent stored = events.findAll().stream()
                .filter(e -> e.getPayload().equals(body)).findFirst().orElseThrow();
        assertNotNull(stored.getProcessedAt());
        assertEquals(WebhookObject.PAGE, stored.getObject());
    }

    @Test
    void aRedeliveredMessageIsNotDeliveredAgain() throws Exception {
        Organization acme = organization();
        String pageId = "p" + UUID.randomUUID();
        connectPage(acme, pageId);
        String body = pagePayload(pageId, "mid-" + UUID.randomUUID());

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                            .header("X-Hub-Signature-256", sign(body)))
                    .andExpect(status().isOk());
        }
        drain();

        long deliveriesForThisPage = deliveredMessages().stream()
                .filter(e -> e.organizationId().equals(acme.getId())).count();
        assertEquals(1, deliveriesForThisPage);
        assertEquals(1, processed.findAll().stream()
                .filter(p -> p.getOrganization().getId().equals(acme.getId())).count());
    }

    @Test
    void aPageNoOrganizationConnectedDeliversNothingButIsStillStored() throws Exception {
        String unknownPage = "p-unknown-" + UUID.randomUUID();
        String body = pagePayload(unknownPage, "mid-" + UUID.randomUUID());
        int before = deliveredMessages().size();

        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Hub-Signature-256", sign(body)))
                .andExpect(status().isOk());
        drain();

        assertEquals(before, deliveredMessages().size());
        MetaWebhookEvent stored = events.findAll().stream()
                .filter(e -> e.getPayload().equals(body)).findFirst().orElseThrow();
        assertNotNull(stored.getProcessedAt());
    }

    @Test
    void aMessageIsRoutedOnlyToTheOrganizationThatConnectedThePage() throws Exception {
        Organization connected = organization();
        Organization unrelated = organization();
        String pageId = "p" + UUID.randomUUID();
        connectPage(connected, pageId);
        String body = pagePayload(pageId, "mid-" + UUID.randomUUID());

        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Hub-Signature-256", sign(body)))
                .andExpect(status().isOk());
        drain();

        assertFalse(deliveredMessages().stream()
                .anyMatch(e -> e.organizationId().equals(unrelated.getId())));
    }

    @Nested
    class Queue {

        @Test
        void aDeliveryIsStoredUnprocessedUntilTheConsumerRuns() throws Exception {
            Organization acme = organization();
            String pageId = "p" + UUID.randomUUID();
            connectPage(acme, pageId);
            String mid = "mid-" + UUID.randomUUID();
            String body = pagePayload(pageId, mid);

            deliver(body);

            assertNull(storedEvent(body).getProcessedAt());
            assertEquals(0, messages(acme.getId(), mid));
            drain();
            assertEquals(1, messages(acme.getId(), mid));
            assertEquals(1, storedEvent(body).getAttempts());
        }

        @Test
        void aPoisonEntryStillGets200AndTheGoodEntryIsStored() throws Exception {
            Organization acme = organization();
            String pageId = "p" + UUID.randomUUID();
            connectPage(acme, pageId);
            String good = "mid-" + UUID.randomUUID();
            String body = payload(entry(pageId, good), entry(pageId, poisonMid()));

            deliver(body);
            drain();

            assertEquals(1, messages(acme.getId(), good));
            MetaWebhookEvent stored = storedEvent(body);
            assertNull(stored.getProcessedAt());
            assertNull(stored.getFailedAt());
            assertEquals(1, stored.getAttempts());
        }

        @Test
        void replayStoresEachMessageOnceAndAPoisonEventStopsAfterMaxAttempts() throws Exception {
            Organization acme = organization();
            String pageId = "p" + UUID.randomUUID();
            connectPage(acme, pageId);
            String good = "mid-" + UUID.randomUUID();
            String body = payload(entry(pageId, good), entry(pageId, poisonMid()));
            deliver(body);
            MutableClock clock = new MutableClock(TestClock.NOW);
            WebhookEventConsumer replaying = consumerAt(clock);

            for (int run = 0; run < workerProperties.maxAttempts() + 2; run++) {
                drain(replaying, clock.instant());
                clock.advance(workerProperties.retryBackoff().plusSeconds(1));
            }

            assertEquals(1, messages(acme.getId(), good));
            assertEquals(1, processedRows(acme.getId(), good));
            MetaWebhookEvent stored = storedEvent(body);
            assertEquals(workerProperties.maxAttempts(), stored.getAttempts());
            assertNotNull(stored.getFailedAt());
            assertNull(stored.getProcessedAt());
        }

        @Test
        void aFailingEventOlderThanTheMaxAgeIsNotRetried() throws Exception {
            Organization acme = organization();
            String pageId = "p" + UUID.randomUUID();
            connectPage(acme, pageId);
            String body = payload(entry(pageId, "mid-" + UUID.randomUUID()), entry(pageId, poisonMid()));
            deliver(body);
            MutableClock clock = new MutableClock(TestClock.NOW.plus(workerProperties.maxAge()));

            drain(consumerAt(clock), clock.instant());
            clock.advance(workerProperties.retryBackoff().plusSeconds(1));
            drain(consumerAt(clock), clock.instant());

            MetaWebhookEvent stored = storedEvent(body);
            assertEquals(1, stored.getAttempts());
            assertNotNull(stored.getFailedAt());
        }

        @Test
        void aDuplicateDeliveryProcessedByTwoConsumersAtOnceIsStoredOnce() throws Exception {
            Organization acme = organization();
            String pageId = "p" + UUID.randomUUID();
            connectPage(acme, pageId);
            String mid = "mid-" + UUID.randomUUID();
            String body = pagePayload(pageId, mid);
            deliver(body);
            JsonNode entry = json.readTree(body).path("entry").get(0);
            CountDownLatch written = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                // Another consumer has written the same message (Meta's retry of it) but not committed yet.
                Future<?> other = pool.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                    processor.processEntry(WebhookObject.PAGE, entry);
                    entityManager.flush();
                    written.countDown();
                    awaitQuietly(release);
                }));
                assertTrue(written.await(WAIT_SECONDS, TimeUnit.SECONDS));
                Future<?> ours = pool.submit(() -> drain());
                LockWaits.awaitBlockedSession(jdbc);
                release.countDown();
                other.get(WAIT_SECONDS, TimeUnit.SECONDS);
                ours.get(WAIT_SECONDS, TimeUnit.SECONDS);
            } finally {
                release.countDown();
                pool.shutdownNow();
            }

            assertEquals(1, messages(acme.getId(), mid));
            assertEquals(1, processedRows(acme.getId(), mid));
            assertNotNull(storedEvent(body).getProcessedAt());
        }
    }

    @Nested
    class EditsAndUnsends {

        private String editPayload(String pageId, String mid, String text) {
            return "{\"object\":\"page\",\"entry\":[{\"id\":\"" + pageId + "\",\"messaging\":[{\"sender\":"
                    + "{\"id\":\"customer\"},\"message_edit\":{\"mid\":\"" + mid + "\",\"text\":\"" + text
                    + "\",\"num_edit\":1}}]}]}";
        }

        private String unsendPayload(String pageId, String mid) {
            return "{\"object\":\"page\",\"entry\":[{\"id\":\"" + pageId + "\",\"messaging\":[{\"sender\":"
                    + "{\"id\":\"customer\"},\"message\":{\"mid\":\"" + mid + "\",\"is_deleted\":true}}]}]}";
        }

        private String body(UUID organizationId, String mid) {
            return jdbc.queryForObject("select body from messages where organization_id = ? and external_message_id = ?",
                    String.class, organizationId, mid);
        }

        private long announced(UUID organizationId) {
            return deliveredMessages().stream().filter(e -> e.organizationId().equals(organizationId)).count();
        }

        @Test
        void anEditUpdatesTheBodyOnceAndAnnouncesIt() throws Exception {
            Organization acme = organization();
            String pageId = "p" + UUID.randomUUID();
            connectPage(acme, pageId);
            String mid = "mid-" + UUID.randomUUID();
            deliver(pagePayload(pageId, mid));
            drain();

            String edit = editPayload(pageId, mid, "Hello, edited");
            deliver(edit);
            deliver(edit);
            drain();

            assertEquals("Hello, edited", body(acme.getId(), mid));
            assertEquals(1, messages(acme.getId(), mid));
            assertEquals(2, announced(acme.getId()));
            assertNotNull(storedEvent(edit).getProcessedAt());
        }

        @Test
        void anUnsendReplacesTheBodyWithTheLabel() throws Exception {
            Organization acme = organization();
            String pageId = "p" + UUID.randomUUID();
            connectPage(acme, pageId);
            String mid = "mid-" + UUID.randomUUID();
            deliver(pagePayload(pageId, mid));
            drain();

            deliver(unsendPayload(pageId, mid));
            drain();

            assertEquals("[Unsent]", body(acme.getId(), mid));
            assertEquals(1, messages(acme.getId(), mid));
        }

        @Test
        void anEditOfAnUnknownMessageChangesNothing() throws Exception {
            Organization acme = organization();
            String pageId = "p" + UUID.randomUUID();
            connectPage(acme, pageId);
            String existing = "mid-" + UUID.randomUUID();
            deliver(pagePayload(pageId, existing));
            drain();
            long announcedBefore = announced(acme.getId());
            String edit = editPayload(pageId, "mid-" + UUID.randomUUID(), "x");

            deliver(edit);
            drain();

            assertEquals(announcedBefore, announced(acme.getId()));
            assertEquals("Hello", body(acme.getId(), existing));
            assertEquals(1, jdbc.queryForObject("select count(*) from messages where organization_id = ?",
                    Integer.class, acme.getId()));
            assertNotNull(storedEvent(edit).getProcessedAt());
        }

        @Test
        void anEditOnlyChangesTheOrganizationThatOwnsTheAccount() throws Exception {
            Organization acme = organization();
            Organization other = organization();
            String acmePage = "p" + UUID.randomUUID();
            String otherPage = "p" + UUID.randomUUID();
            connectPage(acme, acmePage);
            connectPage(other, otherPage);
            String mid = "mid-" + UUID.randomUUID();
            deliver(pagePayload(acmePage, mid));
            deliver(pagePayload(otherPage, mid));
            drain();

            deliver(editPayload(acmePage, mid, "Changed"));
            drain();

            assertEquals("Changed", body(acme.getId(), mid));
            assertEquals("Hello", body(other.getId(), mid));
        }
    }

    @Nested
    class StatusReceipts {

        private static final long SENT_FIRST = 1_700_000_000_000L;
        private static final long SENT_LATER = SENT_FIRST + 3_600_000L;

        private String echoPayload(String pageId, String mid, long timestamp) {
            return "{\"object\":\"page\",\"entry\":[{\"id\":\"" + pageId + "\",\"messaging\":[{\"sender\":"
                    + "{\"id\":\"" + pageId + "\"},\"recipient\":{\"id\":\"customer\"},\"timestamp\":" + timestamp
                    + ",\"message\":{\"mid\":\"" + mid + "\",\"text\":\"Reply\",\"is_echo\":true}}]}]}";
        }

        private String receiptPayload(String pageId, String kind, long watermark) {
            return "{\"object\":\"page\",\"entry\":[{\"id\":\"" + pageId + "\",\"messaging\":[{\"sender\":"
                    + "{\"id\":\"customer\"},\"recipient\":{\"id\":\"" + pageId + "\"},\"" + kind
                    + "\":{\"watermark\":" + watermark + "}}]}]}";
        }

        private String status(UUID organizationId, String mid) {
            return jdbc.queryForObject("select status from messages where organization_id = ?"
                    + " and external_message_id = ?", String.class, organizationId, mid);
        }

        @Test
        void watermarksMoveRepliesForwardOnlyWhateverOrderTheyArriveInAndOnlyForTheOwningOrganization()
                throws Exception {
            Organization acme = organization();
            Organization other = organization();
            String acmePage = "p" + UUID.randomUUID();
            String otherPage = "p" + UUID.randomUUID();
            connectPage(acme, acmePage);
            connectPage(other, otherPage);
            String first = "mid-" + UUID.randomUUID();
            String later = "mid-" + UUID.randomUUID();
            String othersReply = "mid-" + UUID.randomUUID();
            deliver(echoPayload(acmePage, first, SENT_FIRST));
            deliver(echoPayload(acmePage, later, SENT_LATER));
            deliver(echoPayload(otherPage, othersReply, SENT_FIRST));
            drain();
            assertEquals("SENT", status(acme.getId(), first));

            // The read of the first reply arrives before the delivery that covers both.
            deliver(receiptPayload(acmePage, "read", SENT_FIRST));
            drain();
            String lateDelivery = receiptPayload(acmePage, "delivery", SENT_LATER);
            deliver(lateDelivery);
            drain();

            assertEquals("READ", status(acme.getId(), first));
            assertEquals("DELIVERED", status(acme.getId(), later));
            assertEquals("SENT", status(other.getId(), othersReply));
            assertNotNull(storedEvent(lateDelivery).getProcessedAt());
            assertTrue(published.stream(MessageStatusChangedEvent.class)
                    .noneMatch(e -> e.organizationId().equals(other.getId())));
        }
    }
}
