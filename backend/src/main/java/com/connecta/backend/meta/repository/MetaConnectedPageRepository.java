package com.connecta.backend.meta.repository;

import com.connecta.backend.meta.domain.MetaConnectedPage;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MetaConnectedPageRepository extends JpaRepository<MetaConnectedPage, UUID> {
    Page<MetaConnectedPage> findByOrganizationId(UUID organizationId, Pageable pageable);

    Optional<MetaConnectedPage> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Optional<MetaConnectedPage> findByOrganizationIdAndPageId(UUID organizationId, String pageId);

    List<MetaConnectedPage> findAllByPageId(String pageId);

    List<MetaConnectedPage> findAllByHistoryImportedAtIsNullAndTokenInvalidAtIsNull();

    List<MetaConnectedPage> findAllByTokenInvalidAtIsNull();

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedPage p set p.tokenInvalidAt = :at
            where p.id = :id and p.pageAccessTokenEncrypted = :token and p.tokenInvalidAt is null""")
    int markTokenInvalid(@Param("id") UUID id, @Param("token") String rejectedToken, @Param("at") Instant at);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedPage p set p.webhookSubscriptionFailedAt = :failedAt
            where p.id = :id and p.pageAccessTokenEncrypted = :token""")
    int recordWebhookSubscription(@Param("id") UUID id, @Param("token") String token,
            @Param("failedAt") Instant failedAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedPage p set p.tokenInvalidAt = :at
            where p.organization.id in :organizationIds and p.tokenInvalidAt is null""")
    int markInvalidInOrganizations(@Param("organizationIds") Collection<UUID> organizationIds,
            @Param("at") Instant at);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from MetaConnectedPage p where p.organization.id in :organizationIds")
    int deleteInOrganizations(@Param("organizationIds") Collection<UUID> organizationIds);
}
