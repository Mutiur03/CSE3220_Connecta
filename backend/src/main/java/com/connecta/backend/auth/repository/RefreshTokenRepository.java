package com.connecta.backend.auth.repository;

import com.connecta.backend.auth.domain.RefreshToken;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    boolean existsBySessionIdAndCreatedAtGreaterThanEqualAndIdNot(UUID sessionId, Instant createdAt, UUID id);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now where t.id = :id and t.revokedAt is null")
    int claim(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now where t.sessionId = :sessionId and t.revokedAt is null")
    int revokeLiveOfSession(@Param("sessionId") UUID sessionId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true)
    @Query("update RefreshToken t set t.revokedAt = :now where t.user.id = :userId and t.revokedAt is null")
    int revokeAllForUser(@Param("userId") UUID userId, @Param("now") Instant now);

    boolean existsBySessionIdAndRevokedAtIsNullAndExpiresAtAfter(UUID sessionId, Instant now);

    Page<RefreshToken> findByUserIdAndRevokedAtIsNullAndExpiresAtAfter(UUID userId, Instant now, Pageable pageable);

    @Modifying(clearAutomatically = true)
    @Query("update RefreshToken t set t.revokedAt = :now"
            + " where t.user.id = :userId and t.sessionId = :sessionId and t.revokedAt is null and t.expiresAt > :now")
    int revokeSession(@Param("userId") UUID userId, @Param("sessionId") UUID sessionId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true)
    @Query("update RefreshToken t set t.revokedAt = :now"
            + " where t.user.id = :userId and t.sessionId <> :sessionId and t.revokedAt is null")
    int revokeOtherSessions(@Param("userId") UUID userId, @Param("sessionId") UUID sessionId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true)
    @Query("update RefreshToken t set t.lastUsedAt = :now"
            + " where t.user.id = :userId and t.sessionId = :sessionId and t.revokedAt is null"
            + " and t.lastUsedAt < :staleBefore")
    int touchSession(@Param("userId") UUID userId, @Param("sessionId") UUID sessionId,
            @Param("now") Instant now, @Param("staleBefore") Instant staleBefore);

    @Modifying
    int deleteByExpiresAtBefore(Instant cutoff);
}
