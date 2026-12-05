package com.connecta.backend.meta.repository;

import com.connecta.backend.meta.domain.MetaConnectedAccount;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MetaConnectedAccountRepository extends JpaRepository<MetaConnectedAccount, UUID> {
    Page<MetaConnectedAccount> findByOrganizationIdAndPlatform(UUID organizationId, String platform, Pageable pageable);

    Optional<MetaConnectedAccount> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Optional<MetaConnectedAccount> findByOrganizationIdAndPlatformAndExternalAccountId(
            UUID organizationId, String platform, String externalAccountId);

    List<MetaConnectedAccount> findAllByPlatformAndExternalAccountId(String platform, String externalAccountId);

    List<MetaConnectedAccount> findAllByHistoryImportedAtIsNullAndTokenInvalidAtIsNull();

    List<MetaConnectedAccount> findAllByTokenInvalidAtIsNull();

    @Query("""
            select a from MetaConnectedAccount a
            where a.platform = :platform and a.tokenInvalidAt is null
              and (a.tokenExpiresAt is null or a.tokenExpiresAt < :refreshBefore)
              and a.updatedAt < :storedBefore
            order by a.tokenExpiresAt asc nulls first""")
    List<MetaConnectedAccount> findTokensDueForRefresh(@Param("platform") String platform,
            @Param("refreshBefore") Instant refreshBefore, @Param("storedBefore") Instant storedBefore);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedAccount a
            set a.accessTokenEncrypted = :newToken, a.tokenExpiresAt = :expiresAt, a.updatedAt = :now
            where a.id = :id and a.accessTokenEncrypted = :oldToken and a.tokenInvalidAt is null""")
    int replaceToken(@Param("id") UUID id, @Param("oldToken") String oldToken, @Param("newToken") String newToken,
            @Param("expiresAt") Instant expiresAt, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedAccount a set a.tokenInvalidAt = :at
            where a.id = :id and a.accessTokenEncrypted = :token and a.tokenInvalidAt is null""")
    int markTokenInvalid(@Param("id") UUID id, @Param("token") String rejectedToken, @Param("at") Instant at);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedAccount a set a.webhookSubscriptionFailedAt = :failedAt
            where a.id = :id and a.accessTokenEncrypted = :token""")
    int recordWebhookSubscription(@Param("id") UUID id, @Param("token") String token,
            @Param("failedAt") Instant failedAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedAccount a set a.tokenInvalidAt = :at
            where a.platform = :platform and a.externalAccountId = :externalId and a.tokenInvalidAt is null""")
    int markInvalidEverywhere(@Param("platform") String platform, @Param("externalId") String externalAccountId,
            @Param("at") Instant at);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from MetaConnectedAccount a where a.platform = :platform and a.externalAccountId = :externalId")
    int deleteEverywhere(@Param("platform") String platform, @Param("externalId") String externalAccountId);
}
