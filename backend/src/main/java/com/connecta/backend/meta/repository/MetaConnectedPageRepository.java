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

    /** One organization's connected Pages. Scoped by organization, so no other tenant's Page is returned. */
    Page<MetaConnectedPage> findByOrganizationId(UUID organizationId, Pageable pageable);

    Optional<MetaConnectedPage> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Optional<MetaConnectedPage> findByOrganizationIdAndPageId(UUID organizationId, String pageId);

    /**
     * Every organization that connected this Page. Used only to route a webhook event to its tenants, so it is
     * the one lookup that is not scoped by organization.
     */
    List<MetaConnectedPage> findAllByPageId(String pageId);

    /** Valid connections never imported to the end; an invalid one waits for a reconnect instead of retrying. */
    List<MetaConnectedPage> findAllByHistoryImportedAtIsNullAndTokenInvalidAtIsNull();

    /** Every connection whose token still works, for the recent-message sync. */
    List<MetaConnectedPage> findAllByTokenInvalidAtIsNull();

    /**
     * Marks the Page token invalid, only while the row still holds the token Meta rejected: a reconnect that stored
     * a new token in the meantime is not overwritten. Returns the rows changed.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedPage p set p.tokenInvalidAt = :at
            where p.id = :id and p.pageAccessTokenEncrypted = :token and p.tokenInvalidAt is null""")
    int markTokenInvalid(@Param("id") UUID id, @Param("token") String rejectedToken, @Param("at") Instant at);

    /**
     * Records a webhook subscription outcome ({@code failedAt} null when subscribed), only while the row still holds
     * the token that was used, so a reconnect in the meantime keeps its own outcome. Returns the rows changed.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedPage p set p.webhookSubscriptionFailedAt = :failedAt
            where p.id = :id and p.pageAccessTokenEncrypted = :token""")
    int recordWebhookSubscription(@Param("id") UUID id, @Param("token") String token,
            @Param("failedAt") Instant failedAt);

    /** Marks every still-valid Page of these organizations invalid (Meta deauthorized the granting user). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MetaConnectedPage p set p.tokenInvalidAt = :at
            where p.organization.id in :organizationIds and p.tokenInvalidAt is null""")
    int markInvalidInOrganizations(@Param("organizationIds") Collection<UUID> organizationIds,
            @Param("at") Instant at);

    /** Deletes every Page of these organizations with its token; conversations keep (the foreign key nulls). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from MetaConnectedPage p where p.organization.id in :organizationIds")
    int deleteInOrganizations(@Param("organizationIds") Collection<UUID> organizationIds);
}
