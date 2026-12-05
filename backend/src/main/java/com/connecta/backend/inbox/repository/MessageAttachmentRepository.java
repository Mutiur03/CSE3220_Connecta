package com.connecta.backend.inbox.repository;

import com.connecta.backend.inbox.domain.MessageAttachment;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageAttachmentRepository extends JpaRepository<MessageAttachment, UUID> {
    String MIRROR_PENDING = " a.sourceUrl is not null and a.storedFileId is null"
            + " and a.kind <> com.connecta.backend.inbox.domain.AttachmentKind.LINK";

    List<MessageAttachment> findByOrganizationIdAndMessageIdInOrderByCreatedAtAscIdAsc(UUID organizationId,
            Collection<UUID> messageIds);

    default Map<UUID, List<MessageAttachment>> findByMessage(UUID organizationId, Collection<UUID> messageIds) {
        if (messageIds.isEmpty()) {
            return Map.of();
        }
        return findByOrganizationIdAndMessageIdInOrderByCreatedAtAscIdAsc(organizationId, messageIds).stream()
                .collect(Collectors.groupingBy(attachment -> attachment.getMessage().getId()));
    }

    @Query("select a from MessageAttachment a where a.organization.id = :organizationId"
            + " and a.message.id = :messageId and" + MIRROR_PENDING)
    List<MessageAttachment> findMirrorPendingOfMessage(@Param("organizationId") UUID organizationId,
            @Param("messageId") UUID messageId);

    @Query("select a from MessageAttachment a where" + MIRROR_PENDING
            + " and a.createdAt > :since and (a.mirrorAttemptedAt is null or a.mirrorAttemptedAt < :retryBefore)"
            + " order by a.mirrorAttemptedAt asc nulls first, a.createdAt asc")
    List<MessageAttachment> findMirrorPending(@Param("since") Instant since,
            @Param("retryBefore") Instant retryBefore, Limit limit);

    @Query("select a from MessageAttachment a where a.organization.id = :organizationId"
            + " and" + MIRROR_PENDING
            + " and a.createdAt > :since and (a.mirrorAttemptedAt is null or a.mirrorAttemptedAt < :retryBefore)"
            + " order by a.mirrorAttemptedAt asc nulls first, a.createdAt asc")
    List<MessageAttachment> findMirrorPending(@Param("organizationId") UUID organizationId,
            @Param("since") Instant since, @Param("retryBefore") Instant retryBefore, Limit limit);

    @Modifying
    @Query("update MessageAttachment a set a.mirrorAttemptedAt = :now where a.id = :id"
            + " and a.organization.id = :organizationId and a.sourceUrl is not null and a.storedFileId is null"
            + " and (a.mirrorAttemptedAt is null or a.mirrorAttemptedAt < :retryBefore)")
    int claimMirror(@Param("id") UUID id, @Param("organizationId") UUID organizationId, @Param("now") Instant now,
            @Param("retryBefore") Instant retryBefore);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from MessageAttachment a where a.id = :id and a.organization.id = :organizationId")
    Optional<MessageAttachment> findForMirrorUpdate(@Param("id") UUID id,
            @Param("organizationId") UUID organizationId);
}
