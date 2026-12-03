package com.connecta.backend.inbox.service;

import com.connecta.backend.common.service.AdvisoryLockService;
import com.connecta.backend.config.OutboundQueueProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The safety net behind the outbound broker: the stored reply is the truth, the queue only a fast path. Every
 * interval, on one instance at a time, it (1) moves SENDING replies held longer than {@code sending-timeout} to
 * UNCERTAIN, never back to QUEUED, because a consumer that died mid-call may have reached Meta, and (2) publishes
 * again each QUEUED reply that is due and still unpicked: a publish that failed (broker down), a queue that lost its
 * messages, a crash between commit and publish, a retry whose wait is over, or a reply that was skipped behind an
 * earlier one. A duplicate message is harmless, because the consumer claims atomically.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboundMessageSweeper {

    static final String LOCK = "job:outbound-message-sweeper";

    private final OutboundMessageQueue queue;
    private final OutboundMessagePublisher publisher;
    private final OutboundQueueProperties properties;
    private final AdvisoryLockService locks;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${app.outbound.sweep.interval:10s}",
            initialDelayString = "${app.outbound.sweep.interval:10s}")
    void run() {
        try {
            locks.runExclusively(LOCK, () -> {
                expireStuck();
                republishStale();
            });
        } catch (RuntimeException e) {
            log.warn("Outbound sweep failed: {}", e.getClass().getSimpleName());
        }
    }

    /** Marks SENDING replies held too long as UNCERTAIN. Returns how many. */
    public int expireStuck() {
        int expired = queue.expireStuck(clock.instant().minus(properties.sendingTimeout()), properties.batchSize());
        if (expired > 0) {
            log.warn("Outbound sweep: {} replies stuck in SENDING marked UNCERTAIN", expired);
        }
        return expired;
    }

    /** Publishes again the due QUEUED replies nobody picked up, oldest first. Returns how many the broker took. */
    public int republishStale() {
        Instant now = clock.instant();
        List<OutboundMessageQueue.QueuedReply> stale = queue.staleQueued(now.minus(properties.republishAfter()),
                properties.batchSize());
        List<UUID> published = new ArrayList<>();
        for (OutboundMessageQueue.QueuedReply reply : stale) {
            if (!publisher.publish(reply.messageId(), reply.conversationId())) {
                break;
            }
            published.add(reply.messageId());
        }
        queue.touch(published, now);
        if (!stale.isEmpty()) {
            log.info("Outbound sweep: {} of {} stale replies published again", published.size(), stale.size());
        }
        return published.size();
    }
}
