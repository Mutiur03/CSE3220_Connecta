package com.connecta.backend.meta.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The claim on real PostgreSQL: a worker holding a claim open never shares its events with another one
 * ({@code FOR UPDATE SKIP LOCKED}), and a committed claim keeps them away until the back-off passes. The events
 * here are dated long before any other test's, so they are claimed first. Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false"})
@Import(TestClock.class)
@ContextConfiguration(initializers = RandomJwtSecret.class)
class WebhookEventQueueIntegrationTests extends SharedPostgres {

    private static final long WAIT_SECONDS = 20;
    private static final Duration BACKOFF = Duration.ofMinutes(1);
    private static final Instant NOW = TestClock.NOW;

    @Autowired
    WebhookEventQueue queue;

    @Autowired
    MetaWebhookEventRepository events;

    @Autowired
    PlatformTransactionManager transactions;

    /** Three pending events received in order on {@code day}, years before every other test's events. */
    private List<UUID> oldEvents(String day) {
        Instant start = Instant.parse(day + "T00:00:00Z");
        return IntStream.range(0, 3)
                .mapToObj(i -> events.saveAndFlush(new MetaWebhookEvent(WebhookObject.PAGE,
                        "{\"object\":\"page\",\"n\":" + i + "}", start.plusSeconds(i))).getId())
                .toList();
    }

    private static Set<UUID> ids(List<MetaWebhookEvent> claimed) {
        return claimed.stream().map(MetaWebhookEvent::getId).collect(Collectors.toSet());
    }

    @Nested
    class TwoWorkers {

        @Test
        void aSecondWorkerSkipsTheEventsTheFirstHoldsAndNeverWaitsForThem() throws Exception {
            List<UUID> mine = oldEvents("2000-01-01");
            CountDownLatch claimed = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            CompletableFuture<Set<UUID>> first = CompletableFuture.supplyAsync(() ->
                    new TransactionTemplate(transactions).execute(tx -> {
                        Set<UUID> held = ids(queue.claim(NOW, NOW.minus(BACKOFF), 2));
                        claimed.countDown();
                        await(release);
                        return held;
                    }));
            try {
                assertTrue(claimed.await(WAIT_SECONDS, TimeUnit.SECONDS));

                Set<UUID> second = CompletableFuture
                        .supplyAsync(() -> ids(queue.claim(NOW, NOW.minus(BACKOFF), 1)))
                        .get(WAIT_SECONDS, TimeUnit.SECONDS);

                assertEquals(Set.of(mine.get(2)), second);
            } finally {
                release.countDown();
            }
            assertEquals(Set.of(mine.get(0), mine.get(1)), first.get(WAIT_SECONDS, TimeUnit.SECONDS));
        }

        @Test
        void aCommittedClaimIsNotClaimedAgainWithinTheBackoff() {
            List<UUID> mine = oldEvents("2001-01-01");
            Set<UUID> first = ids(queue.claim(NOW, NOW.minus(BACKOFF), mine.size()));

            Set<UUID> again = ids(queue.claim(NOW.plusSeconds(1), NOW.plusSeconds(1).minus(BACKOFF), 1000));
            Set<UUID> afterBackoff = ids(queue.claim(NOW.plus(BACKOFF).plusSeconds(1), NOW.plusSeconds(1), 1000));

            assertTrue(first.containsAll(mine));
            assertTrue(again.stream().noneMatch(mine::contains));
            assertTrue(afterBackoff.containsAll(mine));
            assertEquals(2, events.findById(mine.get(0)).orElseThrow().getAttempts());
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
