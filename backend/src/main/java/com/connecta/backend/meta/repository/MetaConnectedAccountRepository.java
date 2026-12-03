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

    /** Every lookup is scoped to the organization, so another tenant's account is never returned. */
    Page<MetaConnectedAccount> findByOrganizationIdAndPlatform(UUID organizationId, String platform, Pageable pageable);

    Optional<MetaConnectedAccount> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Optional<MetaConnectedAccount> findByOrganizationIdAndPlatformAndExternalAccountId(
            UUID organizationId, String platform, String externalAccountId);

    /**
     * Every organization that connected this account. Used only to route a webhook event to its tenants, so it is
     * the one lookup that is not scoped by organization.
     */
    List<MetaConnectedAccount> findAllByPlatformAndExternalAccountId(String platform, String externalAccountId);

    /** Valid connections never imported to the end; an invalid one waits for a reconnect instead of retrying. */
    List<MetaConnectedAccount> findAllByHistoryImportedAtIsNullAndTokenInvalidAtIsNull();

    /** Every connection whose token still works, for the recent-message sync. */
    List<MetaConnectedAccount> findAllByTokenInvalidAtIsNull();

    /**
     * Accounts of the platform whose valid token expires before {@code refreshBefore} (or has no known expiry) and
     * was stored before {@code storedBefore}. {@code updatedAt} only changes when a token is stored, so it is the
     * token's age. Read across organizations: only the token refresh job uses it.
     */
    @Query("""
            select a from MetaConnectedAccount a
            where a.platform = :platform and a.tokenInvalidAt is null
              and (a.tokenExpiresAt is null or a.tokenExpiresAt < :refreshBefore)
              and a.updatedAt < :storedBefore
            order by a.tokenExpiresAt asc nulls first""")
    List<MetaConnectedAccount> findTokensDueForRefresh(@Param("platform") String platform,
            @Param("refreshBefore") Instant refreshBefore, @Param("storedBefore") Instant storedBefore);

    /**
     * Stores a refreshed token, only while the row still holds the token that was refreshed and is not marked
     * invalid. Two refreshes of the same token, or a refresh racing a reconnect, cannot both write: the loser
     * changes no row.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedAccount a
            set a.accessTokenEncrypted = :newToken, a.tokenExpiresAt = :expiresAt, a.updatedAt = :now
            where a.id = :id and a.accessTokenEncrypted = :oldToken and a.tokenInvalidAt is null""")
    int replaceToken(@Param("id") UUID id, @Param("oldToken") String oldToken, @Param("newToken") String newToken,
            @Param("expiresAt") Instant expiresAt, @Param("now") Instant now);

    /**
     * Marks the token invalid, only while the row still holds the token Meta rejected: a reconnect that stored a
     * new token in the meantime is not overwritten. Returns the rows changed.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedAccount a set a.tokenInvalidAt = :at
            where a.id = :id and a.accessTokenEncrypted = :token and a.tokenInvalidAt is null""")
    int markTokenInvalid(@Param("id") UUID id, @Param("token") String rejectedToken, @Param("at") Instant at);

    /**
     * Records a webhook subscription outcome ({@code failedAt} null when subscribed), only while the row still holds
     * the token that was used, so a reconnect in the meantime keeps its own outcome. Returns the rows changed.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedAccount a set a.webhookSubscriptionFailedAt = :failedAt
            where a.id = :id and a.accessTokenEncrypted = :token""")
    int recordWebhookSubscription(@Param("id") UUID id, @Param("token") String token,
            @Param("failedAt") Instant failedAt);

    /** Marks the account invalid in every organization that connected it (Meta deauthorized it). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedAccount a set a.tokenInvalidAt = :at
            where a.platform = :platform and a.externalAccountId = :externalId and a.tokenInvalidAt is null""")
    int markInvalidEverywhere(@Param("platform") String platform, @Param("externalId") String externalAccountId,
            @Param("at") Instant at);

    /** Deletes the account and its token in every organization; conversations keep (the foreign key nulls). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from MetaConnectedAccount a where a.platform = :platform and a.externalAccountId = :externalId")
    int deleteEverywhere(@Param("platform") String platform, @Param("externalId") String externalAccountId);
}
