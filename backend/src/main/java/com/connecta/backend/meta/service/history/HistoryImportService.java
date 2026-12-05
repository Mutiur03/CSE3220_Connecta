package com.connecta.backend.meta.service.history;

import com.connecta.backend.common.service.AdvisoryLockService;
import com.connecta.backend.config.HistoryImportProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.service.inbound.HistoryImportedEvent;
import com.connecta.backend.inbox.service.inbound.HistoryMessageOutcome;
import com.connecta.backend.inbox.service.inbound.IncomingMessageService;
import com.connecta.backend.meta.domain.HistoryImportFailure;
import com.connecta.backend.inbox.service.conversation.ParticipantNameService;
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
import com.connecta.backend.meta.service.history.exception.HistoryImportInProgressException;
import com.connecta.backend.meta.service.history.exception.HistoryPermissionException;
import com.connecta.backend.meta.service.graph.exception.GraphThrottledException;
import com.connecta.backend.meta.service.history.exception.HistoryFetchException;
import com.connecta.backend.meta.service.webhook.NormalizedMessage;
import com.connecta.backend.meta.service.graph.GraphRateLimiter;
import com.connecta.backend.meta.service.webhook.MessagingMetrics;
import com.connecta.backend.meta.service.oauth.MetaTokenStore;
import com.connecta.backend.meta.service.oauth.TokenCipher;

@Service
@Slf4j
@RequiredArgsConstructor
public class HistoryImportService {
    private static final int PROGRESS_EVERY = 10;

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

    public Optional<HistoryImportResult> importHistory(Channel channel, UUID accountId) {
        return read(channel, accountId, HistoryBounds.of(limits), null, true);
    }

    public Optional<HistoryImportResult> syncRecent(Channel channel, UUID accountId, HistoryBounds bounds,
            Duration budget) {
        return read(channel, accountId, bounds, clock.instant().plus(budget), false);
    }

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

    private void markTokenInvalid(HistorySource source) {
        tokens.markTokenInvalid(source.channel(), source.accountId(), source.encryptedToken());
    }

    private void recordFailure(HistorySource source, HistoryImportFailure failure) {
        store.markFailed(source.channel(), source.accountId(), failure, clock.instant());
    }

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
            tally.truncated = true;
        }
    }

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

        boolean truncated;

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
