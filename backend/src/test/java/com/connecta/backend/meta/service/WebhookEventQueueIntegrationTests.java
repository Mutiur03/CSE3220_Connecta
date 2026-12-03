package com.connecta.backend.meta.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.connecta.backend.meta.domain.MetaWebhookEvent;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.repository.MetaWebhookEventRepository;
import com.connecta.backend.support.RandomJwtSecret;
import com.connecta.backend.support.SharedPostgres;
import com.connecta.backend.support.TestClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The event state on real PostgreSQL: a consumer holding a claim open never shares its event with another one
 * ({@code FOR UPDATE SKIP LOCKED}), a committed claim keeps the event away until the back-off has passed, the
 * sweeper finds only untouched pending events, and the purge keeps what is still needed. The events here are
 * dated long before any other test's, so a test only sees its own. Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false"})
@Import(TestClock.class)
@ContextConfiguration(initializers = RandomJwtSecret.class)
class WebhookEventQueueIntegrationTests extends SharedPostgres {

    private static final long WAIT_SECONDS = 20;
    private static final int LIMIT = 1000;
    private static final Duration BACKOFF = Duration.ofMinutes(1);
    private static final Instant NOW = TestClock.NOW;

    @Autowired
    WebhookEventQueue queue;

    @Autowired
    MetaWebhookEventRepository events;

    @Autowired
    PlatformTransactionManager transactions;

    private UUID eventReceivedAt(String receivedAt) {
        return events.saveAndFlush(new MetaWebhookEvent(WebhookObject.PAGE, "{\"object\":\"page\"}",
                Instant.parse(receivedAt))).getId();
    }

    @Nested
    class TwoConsumers {

        @Test
        void aSecondConsumerSkipsTheEventTheFirstHoldsAndNeverWaitsForIt() throws Exception {
            UUID id = eventReceivedAt("2000-01-01T00:00:00Z");
            CountDownLatch claimed = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            CompletableFuture<Boolean> first = CompletableFuture.supplyAsync(() ->
                    new TransactionTemplate(transactions).execute(tx -> {
                        boolean held = queue.claim(id, NOW, NOW.minus(BACKOFF)).isPresent();
                        claimed.countDown();
                        await(release);
                        return held;
                    }));
            try {
                assertTrue(claimed.await(WAIT_SECONDS, TimeUnit.SECONDS));

                Optional<MetaWebhookEvent> second = CompletableFuture
                        .supplyAsync(() -> queue.claim(id, NOW, NOW.minus(BACKOFF)))
                        .get(WAIT_SECONDS, TimeUnit.SECONDS);

                assertTrue(second.isEmpty());
            } finally {
                release.countDown();
            }
            assertTrue(first.get(WAIT_SECONDS, TimeUnit.SECONDS));
        }

        @Test
        void aCommittedClaimIsNotClaimedAgainWithinTheBackoff() {
            UUID id = eventReceivedAt("2001-01-01T00:00:00Z");

            boolean first = queue.claim(id, NOW, NOW.minus(BACKOFF)).isPresent();
            boolean again = queue.claim(id, NOW.plusSeconds(1), NOW.plusSeconds(1).minus(BACKOFF)).isPresent();
            boolean afterBackoff = queue.claim(id, NOW.plus(BACKOFF).plusSeconds(2),
                    NOW.plusSeconds(2)).isPresent();

            assertTrue(first);
            assertFalse(again);
            assertTrue(afterBackoff);
            assertEquals(2, events.findById(id).orElseThrow().getAttempts());
        }

        @Test
        void aProcessedOrGivenUpEventIsNeverClaimed() {
            UUID processed = eventReceivedAt("2001-02-01T00:00:00Z");
            UUID failed = eventReceivedAt("2001-02-02T00:00:00Z");
            queue.markProcessed(processed, NOW);
            queue.markFailed(failed, NOW);
            Instant farFuture = NOW.plus(Duration.ofDays(365));

            assertTrue(queue.claim(processed, farFuture, farFuture.minus(BACKOFF)).isEmpty());
            assertTrue(queue.claim(failed, farFuture, farFuture.minus(BACKOFF)).isEmpty());
        }
    }

    @Nested
    class Sweep {

        @Test
        void findsOnlyPendingEventsNobodyTouchedSinceTheCutoff() {
            Instant cutoff = Instant.parse("2003-06-01T00:00:00Z");
            UUID untouched = eventReceivedAt("2003-01-01T00:00:00Z");
            UUID tooNew = eventReceivedAt("2003-07-01T00:00:00Z");
            UUID done = eventReceivedAt("2003-01-02T00:00:00Z");
            UUID givenUp = eventReceivedAt("2003-01-03T00:00:00Z");
            UUID triedRecently = eventReceivedAt("2003-01-04T00:00:00Z");
            queue.markProcessed(done, NOW);
            queue.markFailed(givenUp, NOW);
            queue.claim(triedRecently, Instant.parse("2003-06-02T00:00:00Z"), Instant.parse("2003-06-01T00:00:00Z"));

            List<UUID> stale = queue.stalePending(cutoff, LIMIT);

            assertTrue(stale.contains(untouched));
            assertFalse(stale.contains(tooNew));
            assertFalse(stale.contains(done));
            assertFalse(stale.contains(givenUp));
            assertFalse(stale.contains(triedRecently));
        }

        @Test
        void aTriedEventBecomesStaleAgainOnceItsBackoffPassed() {
            UUID id = eventReceivedAt("2003-02-01T00:00:00Z");
            queue.claim(id, Instant.parse("2003-02-02T00:00:00Z"), Instant.parse("2003-02-01T23:59:00Z"));

            assertFalse(queue.stalePending(Instant.parse("2003-02-02T00:00:00Z"), LIMIT).contains(id));
            assertTrue(queue.stalePending(Instant.parse("2003-02-02T00:01:00Z"), LIMIT).contains(id));
        }

        @Test
        void returnsOldestFirstAndNoMoreThanTheLimit() {
            Instant cutoff = Instant.parse("2003-04-01T00:00:00Z");
            eventReceivedAt("2003-03-01T00:00:00Z");
            eventReceivedAt("2003-03-02T00:00:00Z");

            List<UUID> all = queue.stalePending(cutoff, LIMIT);
            List<UUID> limited = queue.stalePending(cutoff, 1);

            assertEquals(List.of(all.get(0)), limited);
        }
    }

    @Nested
    class Purge {

        @Test
        void removesExpiredProcessedAndFailedEventsAndKeepsPendingAndRecentOnes() {
            Instant processedBefore = Instant.parse("2004-06-01T00:00:00Z");
            Instant failedBefore = Instant.parse("2004-05-01T00:00:00Z");
            UUID oldProcessed = eventReceivedAt("2004-01-01T00:00:00Z");
            UUID recentProcessed = eventReceivedAt("2004-01-02T00:00:00Z");
            UUID oldFailed = eventReceivedAt("2004-01-03T00:00:00Z");
            UUID recentFailed = eventReceivedAt("2004-01-04T00:00:00Z");
            UUID pending = eventReceivedAt("2004-01-05T00:00:00Z");
            queue.markProcessed(oldProcessed, Instant.parse("2004-03-01T00:00:00Z"));
            queue.markProcessed(recentProcessed, Instant.parse("2004-07-01T00:00:00Z"));
            queue.markFailed(oldFailed, Instant.parse("2004-03-01T00:00:00Z"));
            queue.markFailed(recentFailed, Instant.parse("2004-06-01T00:00:00Z"));

            int removed = queue.purge(processedBefore, failedBefore);

            assertEquals(2, removed);
            assertFalse(events.existsById(oldProcessed));
            assertFalse(events.existsById(oldFailed));
            assertTrue(events.existsById(recentProcessed));
            assertTrue(events.existsById(recentFailed));
            assertTrue(events.existsById(pending));
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Never released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
