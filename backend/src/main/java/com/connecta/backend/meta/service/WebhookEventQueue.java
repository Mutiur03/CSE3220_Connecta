package com.connecta.backend.meta.service;

import com.connecta.backend.meta.domain.MetaWebhookEvent;
import com.connecta.backend.meta.repository.MetaWebhookEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The state of stored webhook events (Repository over {@code meta_webhook_events}). The broker only says that
 * event X is waiting; this table decides whether X is still to be done. A claim is one short transaction: lock the
 * event with {@code FOR UPDATE SKIP LOCKED}, count the attempt, commit. The attempt time then keeps a duplicate
 * delivery of the same event away until the retry back-off has passed, so processing runs without a lock held and
 * two consumers never process one event at once.
 */
@Service
@RequiredArgsConstructor
public class WebhookEventQueue {

    private final MetaWebhookEventRepository events;

    /** The event if it is still pending and free to take, one attempt more; empty for a done, given-up or held one. */
    @Transactional
    public Optional<MetaWebhookEvent> claim(UUID eventId, Instant now, Instant retryBefore) {
        Optional<MetaWebhookEvent> claimed = events.lockPendingById(eventId, retryBefore);
        claimed.ifPresent(event -> event.recordAttempt(now));
        return claimed;
    }

    /** Pending events untouched since {@code cutoff}, oldest first: the ones the broker may have lost. */
    @Transactional(readOnly = true)
    public List<UUID> stalePending(Instant cutoff, int limit) {
        return events.findStalePendingIds(cutoff, limit);
    }

    @Transactional
    public void markProcessed(UUID eventId, Instant now) {
        events.markProcessed(eventId, now);
    }

    @Transactional
    public void markFailed(UUID eventId, Instant now) {
        events.markFailed(eventId, now);
    }

    /** Deletes processed events older than {@code processedBefore} and failed ones older than {@code failedBefore}. */
    @Transactional
    public int purge(Instant processedBefore, Instant failedBefore) {
        return events.deleteProcessedBefore(processedBefore) + events.deleteFailedBefore(failedBefore);
    }
}
