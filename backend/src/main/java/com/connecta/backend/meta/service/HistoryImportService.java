package com.connecta.backend.meta.service;

import com.connecta.backend.common.service.AdvisoryLockService;
import com.connecta.backend.config.HistoryImportProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.service.HistoryImportedEvent;
import com.connecta.backend.inbox.service.HistoryMessageOutcome;
import com.connecta.backend.inbox.service.IncomingMessageService;
import com.connecta.backend.meta.domain.HistoryImportFailure;
import com.connecta.backend.inbox.service.ParticipantNameService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Reconciles one connected account past conversations with the inbox (idempotent, tenant scoped): a message the
 * organization lacks is stored, one it has is brought in line with Meta (body corrected, missing attachments
 * added), and nothing absent from Meta is deleted. Meta is read page by page and every message is stored in its own short transaction, so no connection
 * is held across a Meta call and a failure part-way keeps what was stored; running again continues. Conversations
 * are read newest first, each stored oldest message first so the conversation last activity ends up right.
 * Stops at the configured limits and then reports {@code truncated}. After a successful run the account is marked
 * imported and one {@link HistoryImportedEvent} is published (no per-message pushes), also when nothing changed, so
 * customers still without a picture get looked up on a reconnect; a failed run publishes it only when it inserted
 * or updated something.
 *
 * <p>Only one import per account runs at a time across all server instances: the guard is a PostgreSQL advisory
 * lock per account (see {@link AdvisoryLockService}), held on one pooled connection for the run.
 *
 * <p>Rate limits: an account, or the whole app, that {@link GraphRateLimiter} has backed off is not read (a
 * {@link GraphThrottledException} is thrown before any request), and a throttle met during a read is recorded there.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class HistoryImportService {

    /** A progress line is logged after this many conversations, so a long import is never silent. */
    private static final int PROGRESS_EVERY = 10;

    /** Lock name prefix; the account id follows, so each account has its own cluster-wide lock. */
    static final String LOCK_PREFIX = "history-import:";

    private final HistoryAccountStore store;
    private final MetaTokenStore tokens;
    private final ConversationHistoryClientFactory clients;
    private final TokenCipher cipher;
    private final IncomingMessageService inbox;
    private final ParticipantNameService names;
    private final ApplicationEventPublisher publisher;
    private final HistoryImportProperties limits;
    private final Clock clock;
    private final GraphRateLimiter rateLimiter;
    private final MessagingMetrics metrics;
    private final AdvisoryLockService locks;

    /**
     * Imports the account history. Empty when the account no longer exists.
     *
     * @throws HistoryImportInProgressException when this account is already being imported
     * @throws GraphThrottledException when the account or the app is backed off, or Meta throttles the read
     * @throws HistoryFetchException when Meta fails; what was stored stays, the account is not marked
     *         imported and the failure code is recorded
     * @throws HistoryPermissionException when Meta refuses to share conversations; the connection is then
     *         marked invalid until it is reconnected
     */
    public Optional<HistoryImportResult> importHistory(Channel channel, UUID accountId) {
        return read(channel, accountId, HistoryBounds.of(limits), null, true);
    }

    /**
     * Template Method over the import: the same read and idempotent store with smaller bounds, as the safety
     * net behind the webhook. It never marks the account imported or failed (a small read says nothing about
     * the full history); on success it records the sync time, and it announces new messages only when it
     * stored some.
     *
     * <p>{@code budget} bounds the time of the read: it is checked between conversations, so one conversation in
     * flight (itself bounded by the page and message caps and the request timeout) may run past it. A read that
     * runs out of time stops like one that reaches a safety ceiling.
     *
     * @throws HistoryImportInProgressException when this account is already being imported or synced
     * @throws GraphThrottledException when the account or the app is backed off, or Meta throttles the read
     */
    public Optional<HistoryImportResult> syncRecent(Channel channel, UUID accountId, HistoryBounds bounds,
            Duration budget) {
        return read(channel, accountId, bounds, clock.instant().plus(budget), false);
    }

    /** Runs the read and counts its result and duration ({@code meta.history.import}). */
    private Optional<HistoryImportResult> read(Channel channel, UUID accountId, HistoryBounds bounds,
            Instant deadline, boolean full) {
        long started = System.nanoTime();
        MessagingMetrics.ImportResult outcome = MessagingMetrics.ImportResult.FAILED;
        try {
            Optional<HistoryImportResult> result = readAccount(channel, accountId, bounds, deadline, full);
            outcome = result.isPresent() ? MessagingMetrics.ImportResult.COMPLETED
                    : MessagingMetrics.ImportResult.MISSING;
            return result;
        } catch (HistoryImportInProgressException e) {
            outcome = MessagingMetrics.ImportResult.IN_PROGRESS;
            throw e;
        } catch (GraphThrottledException e) {
            outcome = MessagingMetrics.ImportResult.THROTTLED;
            throw e;
        } catch (HistoryPermissionException e) {
            outcome = MessagingMetrics.ImportResult.PERMISSION;
            throw e;
        } finally {
            metrics.historyImport(full ? MessagingMetrics.ImportKind.FULL : MessagingMetrics.ImportKind.SYNC,
                    outcome, Duration.ofNanos(System.nanoTime() - started));
        }
    }

    private Optional<HistoryImportResult> readAccount(Channel channel, UUID accountId, HistoryBounds bounds,
            Instant deadline, boolean full) {
        if (rateLimiter.backedOff(accountId)) {
            throw new GraphThrottledException(rateLimiter.appBackedOff() ? GraphThrottledException.Scope.APP
                    : GraphThrottledException.Scope.ACCOUNT, null);
        }
        Optional<HistorySource> source = store.find(channel, accountId);
        if (source.isEmpty()) {
            return Optional.empty();
        }
        AdvisoryLockService.Lease lease = locks.tryLock(LOCK_PREFIX + accountId)
                .orElseThrow(HistoryImportInProgressException::new);
        try {
            HistoryImportResult result = full ? run(source.get(), bounds)
                    : runSync(source.get(), bounds, deadline);
            rateLimiter.recordSuccess(accountId);
            return Optional.of(result);
        } catch (GraphThrottledException e) {
            rateLimiter.record(accountId, e);
            throw e;
        } catch (HistoryPermissionException e) {
            markTokenInvalid(source.get());
            throw e;
        } finally {
            lease.close();
        }
    }

    private HistoryImportResult runSync(HistorySource source, HistoryBounds bounds, Instant deadline) {
        Tally tally = new Tally();
        try {
            readAll(source, tally, bounds, deadline);
        } finally {
            if (tally.changed() > 0) {
                publisher.publishEvent(new HistoryImportedEvent(source.organizationId()));
            }
        }
        if (tally.limitReached) {
            log.warn("Message sync of {} account {} stopped at its safety ceiling or time budget; older changes may"
                    + " be missing",
                    source.channel(), source.accountId());
        }
        store.markSynced(source.channel(), source.accountId(), clock.instant());
        return tally.result();
    }

    private HistoryImportResult run(HistorySource source, HistoryBounds bounds) {
        Tally tally = new Tally();
        boolean completed = false;
        try {
            readAll(source, tally, bounds, null);
            completed = true;
        } catch (HistoryPermissionException e) {
            recordFailure(source, HistoryImportFailure.PERMISSION);
            throw e;
        } catch (HistoryFetchException e) {
            recordFailure(source, HistoryImportFailure.FETCH);
            throw e;
        } finally {
            if (completed || tally.changed() > 0) {
                publisher.publishEvent(new HistoryImportedEvent(source.organizationId()));
            }
        }
        store.markImported(source.channel(), source.accountId(), clock.instant());
        return tally.result();
    }

    /**
     * Meta refused the token or a permission: the connection is marked invalid, so the startup import and the sync
     * skip it until it is reconnected instead of failing the same way every run.
     */
    private void markTokenInvalid(HistorySource source) {
        tokens.markTokenInvalid(source.channel(), source.accountId(), source.encryptedToken());
    }

    private void recordFailure(HistorySource source, HistoryImportFailure failure) {
        store.markFailed(source.channel(), source.accountId(), failure, clock.instant());
    }

    /** Reads until the history ends, a cap is hit, or {@code deadline} (when set) has passed. */
    private void readAll(HistorySource source, Tally tally, HistoryBounds bounds, Instant deadline) {
        String token = cipher.decrypt(source.encryptedToken());
        Iterator<HistoryConversation> history = clients.forChannel(source.channel())
                .conversations(source.externalId(), token, bounds);
        while (!tally.limitReached && history.hasNext()) {
            if (tally.conversations >= bounds.maxConversations()
                    || deadline != null && !clock.instant().isBefore(deadline)) {
                tally.stop();
                break;
            }
            importConversation(source, history.next(), tally, bounds);
            if (tally.conversations % PROGRESS_EVERY == 0) {
                log.info("History import of {} account {}: {} conversations read so far", source.channel(),
                        source.accountId(), tally.conversations);
            }
        }
    }

    private void importConversation(HistorySource source, HistoryConversation conversation, Tally tally,
            HistoryBounds bounds) {
        tally.conversations++;
        for (NormalizedMessage message : conversation.messages()) {
            if (tally.changed() + tally.unchanged >= bounds.maxMessages()) {
                tally.stop();
                return;
            }
            tally.count(storeMessage(source, message));
        }
        names.nameIfAbsent(source.organizationId(), source.channel(), conversation.peerId(), conversation.peerName());
        if (conversation.moreMessages()) {
            // Only this chat has more history than the per-conversation cap; the other chats are still imported.
            tally.truncated = true;
        }
    }

    /**
     * Stores one message in its own transaction. A unique-key violation means the webhook stored the same message
     * (or its customer or conversation) at the same moment; PostgreSQL raises it only after that write committed,
     * so one more run in a fresh transaction finds the rows and reconciles instead of failing the import.
     */
    private HistoryMessageOutcome storeMessage(HistorySource source, NormalizedMessage message) {
        try {
            return inbox.importHistorical(source.account(), message);
        } catch (DataIntegrityViolationException e) {
            log.debug("History import raced the webhook on one message; storing it again");
            return inbox.importHistorical(source.account(), message);
        }
    }

    private static final class Tally {
        int conversations;
        int inserted;
        int updated;
        int unchanged;
        /** Something was left behind: a cap was hit, or a chat has more messages than we keep. */
        boolean truncated;
        /** A cap that covers the whole import was hit, so no further conversation is read. */
        boolean limitReached;

        void stop() {
            truncated = true;
            limitReached = true;
        }

        void count(HistoryMessageOutcome outcome) {
            switch (outcome) {
                case INSERTED -> inserted++;
                case UPDATED -> updated++;
                case UNCHANGED -> unchanged++;
            }
        }

        HistoryImportResult result() {
            return new HistoryImportResult(conversations, inserted, updated, unchanged, truncated);
        }

        int changed() {
            return inserted + updated;
        }
    }
}
