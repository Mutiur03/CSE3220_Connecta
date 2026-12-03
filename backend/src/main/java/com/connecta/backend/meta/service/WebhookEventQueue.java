package com.connecta.backend.meta.service;

import com.connecta.backend.meta.domain.MetaWebhookEvent;
import com.connecta.backend.meta.repository.MetaWebhookEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The stored webhook events as a work queue (Repository over {@code meta_webhook_events}). A claim is one short
 * transaction: lock pending rows with {@code FOR UPDATE SKIP LOCKED}, count the attempt, commit. The attempt time
 * then keeps the event away from every other worker until the retry back-off has passed, so processing runs
 * without a lock held and two workers never take the same event.
 */
@Service
@RequiredArgsConstructor
public class WebhookEventQueue {

    private final MetaWebhookEventRepository events;

    /** Up to {@code limit} pending events not tried since {@code retryBefore}, oldest first, each one attempt more. */
    @Transactional
    public List<MetaWebhookEvent> claim(Instant now, Instant retryBefore, int limit) {
        List<MetaWebhookEvent> claimed = events.lockPending(retryBefore, limit);
        claimed.forEach(event -> event.recordAttempt(now));
        return claimed;
    }

    @Transactional
    public void markProcessed(UUID eventId, Instant now) {
        events.markProcessed(eventId, now);
    }

    @Transactional
    public void markFailed(UUID eventId, Instant now) {
        events.markFailed(eventId, now);
    }
}
