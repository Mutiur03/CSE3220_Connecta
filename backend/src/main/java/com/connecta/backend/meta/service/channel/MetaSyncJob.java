package com.connecta.backend.meta.service.channel;

import com.connecta.backend.common.service.AdvisoryLockService;
import com.connecta.backend.config.MetaSyncConfig;
import com.connecta.backend.config.MetaSyncProperties;
import com.connecta.backend.meta.service.graph.GraphRateLimiter;
import com.connecta.backend.meta.service.graph.exception.GraphThrottledException;
import com.connecta.backend.meta.service.history.HistoryAccountStore;
import com.connecta.backend.meta.service.history.HistoryBounds;
import com.connecta.backend.meta.service.history.HistoryImportResult;
import com.connecta.backend.meta.service.history.HistoryImportService;
import com.connecta.backend.meta.service.history.PendingHistoryImport;
import com.connecta.backend.meta.service.history.exception.HistoryImportInProgressException;
import com.connecta.backend.meta.service.webhook.MessagingMetrics;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
class MetaSyncJob {
    static final String LOCK = "job:meta-sync";

    private final HistoryImportService imports;
    private final HistoryAccountStore store;
    private final MetaSyncProperties properties;
    private final Executor executor;
    private final GraphRateLimiter rateLimiter;
    private final Clock clock;
    private final MessagingMetrics metrics;
    private final AdvisoryLockService locks;
    private final AtomicBoolean running = new AtomicBoolean();

    MetaSyncJob(HistoryImportService imports, HistoryAccountStore store, MetaSyncProperties properties,
            @Qualifier(MetaSyncConfig.EXECUTOR) Executor executor, GraphRateLimiter rateLimiter, Clock clock,
            MessagingMetrics metrics, AdvisoryLockService locks) {
        this.imports = imports;
        this.store = store;
        this.properties = properties;
        this.executor = executor;
        this.rateLimiter = rateLimiter;
        this.clock = clock;
        this.metrics = metrics;
        this.locks = locks;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onStartup() {
        sync();
    }

    @Scheduled(fixedDelayString = "${app.meta.sync.interval:10m}",
            initialDelayString = "${app.meta.sync.interval:10m}")
    void sync() {
        if (!properties.enabled()) {
            return;
        }
        if (!running.compareAndSet(false, true)) {
            log.info("Message sync skipped: the previous run is still going");
            return;
        }
        try {
            executor.execute(this::syncAll);
        } catch (RejectedExecutionException e) {
            running.set(false);
            log.info("Message sync skipped: the sync workers are busy");
        }
    }

    void syncAll() {
        try {
            if (!locks.runExclusively(LOCK, this::syncLocked)) {
                log.info("Message sync skipped: another instance is running it");
            }
        } catch (RuntimeException e) {
            log.warn("Message sync could not take its lock: {}", e.getClass().getSimpleName());
        } finally {
            running.set(false);
        }
    }

    private void syncLocked() {
        long started = System.nanoTime();
        MessagingMetrics.SyncRun result = MessagingMetrics.SyncRun.FAILED;
        try {
            List<PendingHistoryImport> accounts = store.connected();
            Run run = new Run(interleaveByOrganization(accounts));
            List<CompletableFuture<Void>> helpers = new ArrayList<>();
            for (int i = 1; i < Math.min(properties.parallelism(), accounts.size()); i++) {
                try {
                    helpers.add(CompletableFuture.runAsync(() -> work(run), executor));
                } catch (RejectedExecutionException e) {
                    log.debug("Message sync runs with fewer workers: the pool is busy");
                }
            }
            work(run);
            CompletableFuture.allOf(helpers.toArray(CompletableFuture[]::new)).join();
            report(run);
            result = run.queue.isEmpty() ? MessagingMetrics.SyncRun.COMPLETED : MessagingMetrics.SyncRun.PAUSED;
        } catch (RuntimeException e) {
            log.warn("Message sync could not run: {}", e.getClass().getSimpleName());
        } finally {
            metrics.syncRun(result, Duration.ofNanos(System.nanoTime() - started));
        }
    }

    private void work(Run run) {
        PendingHistoryImport account;
        while ((account = run.queue.poll()) != null) {
            if (rateLimiter.appBackedOff()) {
                run.queue.add(account);
                return;
            }
            syncOne(account, run);
        }
    }

    private void syncOne(PendingHistoryImport account, Run run) {
        if (rateLimiter.backedOff(account.accountId())) {
            run.backedOff.incrementAndGet();
            metrics.syncAccount(MessagingMetrics.SyncAccount.BACKED_OFF);
            return;
        }
        try {
            run.stored.addAndGet(imports.syncRecent(account.channel(), account.accountId(), boundsFor(account),
                    properties.accountBudget()).map(HistoryImportResult::messagesInserted).orElse(0));
            metrics.syncAccount(MessagingMetrics.SyncAccount.SYNCED);
        } catch (HistoryImportInProgressException e) {
            metrics.syncAccount(MessagingMetrics.SyncAccount.SKIPPED);
            log.debug("Message sync skipped for {} account {}: import running", account.channel(),
                    account.accountId());
        } catch (GraphThrottledException e) {
            run.backedOff.incrementAndGet();
            metrics.syncAccount(MessagingMetrics.SyncAccount.BACKED_OFF);
            log.info("Message sync of {} account {} throttled by Meta ({})", account.channel(),
                    account.accountId(), e.scope());
        } catch (RuntimeException e) {
            run.failed.incrementAndGet();
            metrics.syncAccount(MessagingMetrics.SyncAccount.FAILED);
            log.warn("Message sync of {} account {} failed: {}", account.channel(), account.accountId(),
                    e.getClass().getSimpleName());
        }
    }

    private void report(Run run) {
        int left = run.queue.size();
        if (left > 0) {
            log.warn("Message sync paused: Meta throttles the app; {} accounts wait for the next run", left);
        }
        log.info("Message sync: {} accounts, {} stored, {} failed, {} backed off", run.total, run.stored.get(),
                run.failed.get(), run.backedOff.get());
    }

    static List<PendingHistoryImport> interleaveByOrganization(List<PendingHistoryImport> accounts) {
        Map<UUID, Deque<PendingHistoryImport>> byOrganization = new LinkedHashMap<>();
        for (PendingHistoryImport account : accounts) {
            byOrganization.computeIfAbsent(account.organizationId(), id -> new ArrayDeque<>()).add(account);
        }
        List<PendingHistoryImport> interleaved = new ArrayList<>(accounts.size());
        while (!byOrganization.isEmpty()) {
            Iterator<Deque<PendingHistoryImport>> organizations = byOrganization.values().iterator();
            while (organizations.hasNext()) {
                Deque<PendingHistoryImport> organization = organizations.next();
                interleaved.add(organization.poll());
                if (organization.isEmpty()) {
                    organizations.remove();
                }
            }
        }
        return interleaved;
    }

    private HistoryBounds boundsFor(PendingHistoryImport account) {
        Instant lastSyncedAt = store.lastSyncedAt(account.channel(), account.accountId()).orElse(null);
        return properties.bounds(properties.since(lastSyncedAt, clock.instant()));
    }

    private static final class Run {
        final Queue<PendingHistoryImport> queue;
        final int total;
        final AtomicInteger stored = new AtomicInteger();
        final AtomicInteger failed = new AtomicInteger();
        final AtomicInteger backedOff = new AtomicInteger();

        Run(List<PendingHistoryImport> accounts) {
            this.queue = new ConcurrentLinkedQueue<>(accounts);
            this.total = accounts.size();
        }
    }
}
