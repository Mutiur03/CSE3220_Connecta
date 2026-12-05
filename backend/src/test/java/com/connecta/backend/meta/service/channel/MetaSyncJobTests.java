package com.connecta.backend.meta.service.channel;

import com.connecta.backend.common.service.InMemoryLocks;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.MetaSyncProperties;
import com.connecta.backend.inbox.domain.Channel;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import com.connecta.backend.meta.service.history.exception.HistoryImportInProgressException;
import com.connecta.backend.meta.service.graph.exception.GraphThrottledException;
import com.connecta.backend.meta.service.history.exception.HistoryFetchException;
import com.connecta.backend.meta.service.history.HistoryImportService;
import com.connecta.backend.meta.service.history.PendingHistoryImport;
import com.connecta.backend.meta.service.history.HistoryAccountStore;
import com.connecta.backend.meta.service.history.HistoryImportResult;
import com.connecta.backend.meta.service.graph.GraphRateLimiter;
import com.connecta.backend.meta.service.webhook.MessagingMetrics;
import com.connecta.backend.meta.service.history.HistoryBounds;
import com.connecta.backend.meta.service.graph.MeterCounts;

class MetaSyncJobTests {
    private final InMemoryLocks locks = new InMemoryLocks();

    private static final MetaSyncProperties ON = MetaSyncProperties.defaults();
    private static final MetaSyncProperties OFF = new MetaSyncProperties(false, null, 0, 0, null, null, 0, null);
    private static final Instant NOW = Instant.parse("2026-11-28T12:00:00Z");

    private static final HistoryBounds FIRST_RUN = ON.bounds(ON.since(null, NOW));
    private static final Duration BUDGET = ON.accountBudget();

    private final HistoryImportService imports = mock(HistoryImportService.class);
    private final HistoryAccountStore store = mock(HistoryAccountStore.class);
    private final GraphRateLimiter rateLimiter = mock(GraphRateLimiter.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final PendingHistoryImport page = new PendingHistoryImport(Channel.MESSENGER, UUID.randomUUID());
    private final PendingHistoryImport instagram = new PendingHistoryImport(Channel.INSTAGRAM, UUID.randomUUID());
    private final PendingHistoryImport otherPage = new PendingHistoryImport(Channel.MESSENGER, UUID.randomUUID());

    private MetaSyncJob job(MetaSyncProperties properties, Executor executor) {
        return new MetaSyncJob(imports, store, properties, executor, rateLimiter, Clock.fixed(NOW, ZoneOffset.UTC), new MessagingMetrics(meters), locks);
    }

    private static Optional<HistoryImportResult> stored(int inserted) {
        return Optional.of(new HistoryImportResult(1, inserted, 0, 0, false));
    }

    @Nested
    class Visiting {
        @Test
        void everyConnectedAccountIsSyncedWithTheSmallBounds() {
            when(store.connected()).thenReturn(List.of(page, instagram));
            when(imports.syncRecent(any(), any(), any(), any())).thenReturn(stored(1));

            job(ON, Runnable::run).sync();

            verify(imports).syncRecent(Channel.MESSENGER, page.accountId(), FIRST_RUN, BUDGET);
            verify(imports).syncRecent(Channel.INSTAGRAM, instagram.accountId(), FIRST_RUN, BUDGET);
        }

        @Test
        void anAccountSyncedBeforeIsReadFromItsLastSyncMinusTheOverlap() {
            Instant lastSyncedAt = NOW.minus(Duration.ofHours(3));
            when(store.connected()).thenReturn(List.of(page, instagram));
            when(store.lastSyncedAt(Channel.MESSENGER, page.accountId())).thenReturn(Optional.of(lastSyncedAt));
            when(imports.syncRecent(any(), any(), any(), any())).thenReturn(stored(1));

            job(ON, Runnable::run).sync();

            verify(imports).syncRecent(Channel.MESSENGER, page.accountId(),
                    ON.bounds(lastSyncedAt.minus(Duration.ofMinutes(15))), BUDGET);
            verify(imports).syncRecent(Channel.INSTAGRAM, instagram.accountId(), FIRST_RUN, BUDGET);
        }

        @Test
        void oneFailingAccountNeverStopsTheOthers() {
            when(store.connected()).thenReturn(List.of(page, instagram, otherPage));
            when(imports.syncRecent(Channel.MESSENGER, page.accountId(), FIRST_RUN, BUDGET))
                    .thenThrow(new HistoryFetchException("down"));
            when(imports.syncRecent(Channel.INSTAGRAM, instagram.accountId(), FIRST_RUN, BUDGET))
                    .thenThrow(new IllegalStateException("token"));
            when(imports.syncRecent(Channel.MESSENGER, otherPage.accountId(), FIRST_RUN, BUDGET)).thenReturn(stored(2));

            assertDoesNotThrow(() -> job(ON, Runnable::run).sync());

            verify(imports).syncRecent(Channel.MESSENGER, otherPage.accountId(), FIRST_RUN, BUDGET);
        }

        @Test
        void anAccountBeingImportedIsSkippedAndTheRestContinue() {
            when(store.connected()).thenReturn(List.of(page, instagram));
            when(imports.syncRecent(Channel.MESSENGER, page.accountId(), FIRST_RUN, BUDGET))
                    .thenThrow(new HistoryImportInProgressException());
            when(imports.syncRecent(Channel.INSTAGRAM, instagram.accountId(), FIRST_RUN, BUDGET)).thenReturn(stored(0));

            assertDoesNotThrow(() -> job(ON, Runnable::run).sync());

            verify(imports).syncRecent(Channel.INSTAGRAM, instagram.accountId(), FIRST_RUN, BUDGET);
        }

        @Test
        void aStoreFailureIsContained() {
            when(store.connected()).thenThrow(new IllegalStateException("db"));

            assertDoesNotThrow(() -> job(ON, Runnable::run).sync());

            verifyNoInteractions(imports);
        }
    }

    @Nested
    class Scheduling {
        @Test
        void aDisabledSyncDoesNothing() {
            job(OFF, Runnable::run).sync();
            job(OFF, Runnable::run).onStartup();

            verifyNoInteractions(store, imports);
        }

        @Test
        void startupRunsTheSyncToo() {
            when(store.connected()).thenReturn(List.of(page));
            when(imports.syncRecent(any(), any(), any(), any())).thenReturn(stored(0));

            job(ON, Runnable::run).onStartup();

            verify(imports).syncRecent(Channel.MESSENGER, page.accountId(), FIRST_RUN, BUDGET);
        }

        @Test
        void theBatchRunsOnTheExecutorNotOnTheCallingThread() {
            Runnable[] queued = new Runnable[1];
            when(store.connected()).thenReturn(List.of());

            job(ON, task -> queued[0] = task).sync();

            verify(store, never()).connected();
            queued[0].run();
            verify(store).connected();
        }

        @Test
        void aBusyExecutorDropsTheRunWithoutFailing() {
            Executor busy = task -> {
                throw new RejectedExecutionException("busy");
            };

            assertDoesNotThrow(() -> job(ON, busy).sync());

            verifyNoInteractions(store, imports);
        }
    }

    @Nested
    class RateLimits {
        @Test
        void anAccountInBackOffIsSkippedAndTheOthersAreSynced() {
            when(store.connected()).thenReturn(List.of(page, instagram));
            when(rateLimiter.backedOff(page.accountId())).thenReturn(true);
            when(imports.syncRecent(any(), any(), any(), any())).thenReturn(stored(0));

            job(ON, Runnable::run).sync();

            verify(imports, never()).syncRecent(eq(Channel.MESSENGER), eq(page.accountId()), any(), any());
            verify(imports).syncRecent(Channel.INSTAGRAM, instagram.accountId(), FIRST_RUN, BUDGET);
        }

        @Test
        void anAppThrottleStopsTheRunAndTheNextRunStartsAgain() {
            when(store.connected()).thenReturn(List.of(page, instagram, otherPage));
            when(imports.syncRecent(Channel.MESSENGER, page.accountId(), FIRST_RUN, BUDGET))
                    .thenThrow(new GraphThrottledException(GraphThrottledException.Scope.APP, null));
            when(rateLimiter.appBackedOff()).thenReturn(false, true);
            MetaSyncJob job = job(ON, Runnable::run);

            job.sync();

            verify(imports).syncRecent(any(), any(), any(), any());
            when(rateLimiter.appBackedOff()).thenReturn(false);
            when(imports.syncRecent(any(), any(), any(), any())).thenReturn(stored(0));
            job.sync();
            verify(imports).syncRecent(Channel.INSTAGRAM, instagram.accountId(), FIRST_RUN, BUDGET);
        }
    }

    @Nested
    class Fairness {
        private final UUID acme = UUID.randomUUID();
        private final UUID globex = UUID.randomUUID();
        private final UUID initech = UUID.randomUUID();

        private PendingHistoryImport account(UUID organizationId) {
            return new PendingHistoryImport(Channel.MESSENGER, UUID.randomUUID(), organizationId);
        }

        @Test
        void accountsAreTakenRoundRobinAcrossOrganizations() {
            PendingHistoryImport a1 = account(acme);
            PendingHistoryImport a2 = account(acme);
            PendingHistoryImport a3 = account(acme);
            PendingHistoryImport g1 = account(globex);
            PendingHistoryImport i1 = account(initech);
            PendingHistoryImport g2 = account(globex);

            assertEquals(List.of(a1, g1, i1, a2, g2, a3),
                    MetaSyncJob.interleaveByOrganization(List.of(a1, a2, a3, g1, i1, g2)));
        }

        @Test
        void aLargeOrganizationDoesNotDelayTheFirstAccountOfTheOthers() {
            PendingHistoryImport a1 = account(acme);
            PendingHistoryImport a2 = account(acme);
            PendingHistoryImport a3 = account(acme);
            PendingHistoryImport g1 = account(globex);
            when(store.connected()).thenReturn(List.of(a1, a2, a3, g1));
            when(imports.syncRecent(any(), any(), any(), any())).thenReturn(stored(0));

            job(ON, Runnable::run).sync();

            InOrder order = inOrder(imports);
            order.verify(imports).syncRecent(Channel.MESSENGER, a1.accountId(), FIRST_RUN, BUDGET);
            order.verify(imports).syncRecent(Channel.MESSENGER, g1.accountId(), FIRST_RUN, BUDGET);
            order.verify(imports).syncRecent(Channel.MESSENGER, a2.accountId(), FIRST_RUN, BUDGET);
            order.verify(imports).syncRecent(Channel.MESSENGER, a3.accountId(), FIRST_RUN, BUDGET);
        }
    }

    @Nested
    class Parallelism {
        private final MetaSyncProperties threeWorkers =
                new MetaSyncProperties(true, null, 0, 0, null, null, 3, Duration.ofSeconds(45));
        private final List<Runnable> queued = new ArrayList<>();

        private final Executor counting = task -> {
            queued.add(task);
            task.run();
        };

        @Test
        void aRunStartsUpToParallelismWorkersThatShareOneQueueAndEachAccountIsSyncedOnce() {
            List<PendingHistoryImport> five = List.of(page, instagram, otherPage,
                    new PendingHistoryImport(Channel.MESSENGER, UUID.randomUUID()),
                    new PendingHistoryImport(Channel.INSTAGRAM, UUID.randomUUID()));
            when(store.connected()).thenReturn(five);
            when(imports.syncRecent(any(), any(), any(), any())).thenReturn(stored(0));

            job(threeWorkers, counting).sync();

            assertEquals(3, queued.size(), "the run itself plus two more workers");
            verify(imports, times(5)).syncRecent(any(), any(), any(), any());
        }

        @Test
        void fewerAccountsThanWorkersStartNoIdleWorkers() {
            when(store.connected()).thenReturn(List.of(page));
            when(imports.syncRecent(any(), any(), any(), any())).thenReturn(stored(0));

            job(threeWorkers, counting).sync();

            assertEquals(1, queued.size());
        }

        @Test
        void aBusyPoolRunsTheWholeQueueWithFewerWorkers() {
            when(store.connected()).thenReturn(List.of(page, instagram, otherPage));
            when(imports.syncRecent(any(), any(), any(), any())).thenReturn(stored(0));
            Executor onlyTheRun = task -> {
                if (!queued.isEmpty()) {
                    throw new RejectedExecutionException("busy");
                }
                queued.add(task);
                task.run();
            };

            job(threeWorkers, onlyTheRun).sync();

            verify(imports, times(3)).syncRecent(any(), any(), any(), any());
        }

        @Test
        void eachAccountGetsTheConfiguredTimeBudget() {
            when(store.connected()).thenReturn(List.of(page));
            when(imports.syncRecent(any(), any(), any(), any())).thenReturn(stored(0));

            job(threeWorkers, Runnable::run).sync();

            verify(imports).syncRecent(eq(Channel.MESSENGER), eq(page.accountId()), any(),
                    eq(Duration.ofSeconds(45)));
        }

        @Test
        void aRunStillGoingDropsTheNextOne() {
            when(store.connected()).thenReturn(List.of(page));
            when(imports.syncRecent(any(), any(), any(), any())).thenReturn(stored(0));
            MetaSyncJob job = job(threeWorkers, queued::add);

            job.sync();
            job.sync();
            assertEquals(1, queued.size());

            queued.remove(0).run();
            job.sync();
            assertEquals(1, queued.size(), "the run is over, the next one starts");
        }
    }

    @Nested
    class Meters {
        @Test
        void aRunCountsItsAccountsByResultAndRecordsItsDuration() {
            when(store.connected()).thenReturn(List.of(page, instagram, otherPage));
            when(imports.syncRecent(Channel.MESSENGER, page.accountId(), FIRST_RUN, BUDGET)).thenReturn(stored(1));
            when(imports.syncRecent(Channel.INSTAGRAM, instagram.accountId(), FIRST_RUN, BUDGET))
                    .thenThrow(new HistoryImportInProgressException());
            when(imports.syncRecent(Channel.MESSENGER, otherPage.accountId(), FIRST_RUN, BUDGET))
                    .thenThrow(new IllegalStateException("token abc"));

            job(ON, Runnable::run).sync();

            assertEquals(1, MeterCounts.of(meters, "meta.sync.accounts", "result", "synced"));
            assertEquals(1, MeterCounts.of(meters, "meta.sync.accounts", "result", "skipped"));
            assertEquals(1, MeterCounts.of(meters, "meta.sync.accounts", "result", "failed"));
            assertEquals(1, MeterCounts.of(meters, "meta.sync.runs", "result", "completed"));
            assertEquals(1, meters.get("meta.sync.duration").timer().count());
        }

        @Test
        void aRunThatCouldNotListTheAccountsIsCountedFailed() {
            when(store.connected()).thenThrow(new IllegalStateException("db"));

            job(ON, Runnable::run).sync();

            assertEquals(1, MeterCounts.of(meters, "meta.sync.runs", "result", "failed"));
        }

        @Test
        void aBackedOffAccountIsCountedBackedOffAndAnAppBackOffPausesTheRun() {
            when(store.connected()).thenReturn(List.of(page, instagram));
            when(rateLimiter.backedOff(page.accountId())).thenReturn(true);
            when(rateLimiter.appBackedOff()).thenReturn(false, true);
            when(imports.syncRecent(any(), any(), any(), any())).thenReturn(stored(0));

            job(ON, Runnable::run).sync();

            assertEquals(1, MeterCounts.of(meters, "meta.sync.accounts", "result", "backed_off"));
            assertEquals(1, MeterCounts.of(meters, "meta.sync.runs", "result", "paused"));
        }
    }

    @Nested
    class ClusterLock {
        @Test
        void aRunIsSkippedWhileAnotherInstanceHoldsTheLock() {
            locks.holdElsewhere(MetaSyncJob.LOCK);

            job(ON, Runnable::run).sync();

            verifyNoInteractions(imports, store);
        }

        @Test
        void aSkippedRunDoesNotBlockTheNextOneAndTheLockIsReleasedAfterARun() {
            MetaSyncJob job = job(ON, Runnable::run);
            when(store.connected()).thenReturn(List.of());
            locks.holdElsewhere(MetaSyncJob.LOCK);
            job.sync();
            verifyNoInteractions(store);

            locks.release(MetaSyncJob.LOCK);
            job.sync();

            verify(store).connected();
            org.junit.jupiter.api.Assertions.assertFalse(locks.isHeld(MetaSyncJob.LOCK));
        }
    }
}
