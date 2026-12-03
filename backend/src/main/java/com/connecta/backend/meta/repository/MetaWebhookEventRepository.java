package com.connecta.backend.meta.repository;

import com.connecta.backend.meta.domain.MetaWebhookEvent;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MetaWebhookEventRepository extends JpaRepository<MetaWebhookEvent, UUID> {

    /**
     * Pending events (neither processed nor failed) not tried since {@code retryBefore}, oldest first, row-locked
     * until the transaction ends. SKIP LOCKED leaves rows another worker holds to that worker, so two workers never
     * claim the same event.
     */
    @Query(value = "select * from meta_webhook_events where processed_at is null and failed_at is null"
            + " and (last_attempt_at is null or last_attempt_at < :retryBefore)"
            + " order by received_at limit :limit for update skip locked", nativeQuery = true)
    List<MetaWebhookEvent> lockPending(@Param("retryBefore") Instant retryBefore, @Param("limit") int limit);

    @Modifying
    @Query("update MetaWebhookEvent e set e.processedAt = :now where e.id = :id")
    int markProcessed(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying
    @Query("update MetaWebhookEvent e set e.failedAt = :now where e.id = :id")
    int markFailed(@Param("id") UUID id, @Param("now") Instant now);

    /** Received time of the oldest pending event, null when none (served by meta_webhook_events_pending_idx). */
    @Query("select min(e.receivedAt) from MetaWebhookEvent e where e.processedAt is null and e.failedAt is null")
    Instant oldestPendingReceivedAt();

    @Query("select count(e) from MetaWebhookEvent e where e.processedAt is null and e.failedAt is null")
    long countPending();
}
