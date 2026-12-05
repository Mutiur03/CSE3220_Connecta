package com.connecta.backend.inbox.service.outbound;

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

    public int expireStuck() {
        int expired = queue.expireStuck(clock.instant().minus(properties.sendingTimeout()), properties.batchSize());
        if (expired > 0) {
            log.warn("Outbound sweep: {} replies stuck in SENDING marked UNCERTAIN", expired);
        }
        return expired;
    }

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
