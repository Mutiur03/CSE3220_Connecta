package com.connecta.backend.meta.service.webhook;

import com.connecta.backend.meta.domain.MetaWebhookEvent;
import com.connecta.backend.meta.repository.MetaWebhookEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WebhookEventQueue {
    private final MetaWebhookEventRepository events;

    @Transactional
    public Optional<MetaWebhookEvent> claim(UUID eventId, Instant now, Instant retryBefore) {
        Optional<MetaWebhookEvent> claimed = events.lockPendingById(eventId, retryBefore);
        claimed.ifPresent(event -> event.recordAttempt(now));
        return claimed;
    }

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

    @Transactional
    public int purge(Instant processedBefore, Instant failedBefore) {
        return events.deleteProcessedBefore(processedBefore) + events.deleteFailedBefore(failedBefore);
    }
}
