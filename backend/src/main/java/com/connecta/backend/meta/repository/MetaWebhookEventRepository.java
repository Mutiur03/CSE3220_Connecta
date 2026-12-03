package com.connecta.backend.meta.repository;

import com.connecta.backend.meta.domain.MetaWebhookEvent;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MetaWebhookEventRepository extends JpaRepository<MetaWebhookEvent, UUID> {

    /**
     * The event when it is still pending (neither processed nor failed) and not tried since {@code retryBefore},
     * row-locked until the transaction ends. SKIP LOCKED leaves a row another consumer holds to that consumer, so
     * two deliveries of the same event never run at once.
     */
    @Query(value = "select * from meta_webhook_events where id = :id and processed_at is null and failed_at is null"
            + " and (last_attempt_at is null or last_attempt_at < :retryBefore) for update skip locked",
            nativeQuery = true)
    Optional<MetaWebhookEvent> lockPendingById(@Param("id") UUID id, @Param("retryBefore") Instant retryBefore);

    /**
     * Ids of pending events nobody has touched since {@code cutoff}: published but lost (broker down, crash before
     * the publish), or tried and waiting for the retry back-off. Oldest first.
     */
    @Query(value = "select id from meta_webhook_events where processed_at is null and failed_at is null"
            + " and coalesce(last_attempt_at, received_at) < :cutoff order by received_at limit :limit",
            nativeQuery = true)
    List<UUID> findStalePendingIds(@Param("cutoff") Instant cutoff, @Param("limit") int limit);

    @Modifying
    @Query("update MetaWebhookEvent e set e.processedAt = :now where e.id = :id")
    int markProcessed(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying
    @Query("update MetaWebhookEvent e set e.failedAt = :now where e.id = :id")
    int markFailed(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying
    @Query("delete from MetaWebhookEvent e where e.processedAt is not null and e.processedAt < :before")
    int deleteProcessedBefore(@Param("before") Instant before);

    @Modifying
    @Query("delete from MetaWebhookEvent e where e.failedAt is not null and e.failedAt < :before")
    int deleteFailedBefore(@Param("before") Instant before);

    /** Received time of the oldest pending event, null when none (served by meta_webhook_events_pending_idx). */
    @Query("select min(e.receivedAt) from MetaWebhookEvent e where e.processedAt is null and e.failedAt is null")
    Instant oldestPendingReceivedAt();

    @Query("select count(e) from MetaWebhookEvent e where e.processedAt is null and e.failedAt is null")
    long countPending();
}
