package com.connecta.backend.auth.repository;

import com.connecta.backend.auth.domain.PasswordResetToken;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, UUID> {

    Optional<PasswordResetToken> findByTokenHash(String tokenHash);

    /** Deletes every token of the user: a new request replaces the old link, a used link kills its siblings. */
    @Modifying
    @Query("delete from PasswordResetToken t where t.user.id = :userId")
    void deleteAllForUser(@Param("userId") UUID userId);

    /**
     * Compare-and-delete on one token. Returns 1 for the single caller that uses it and 0 for every other
     * concurrent caller, so a link cannot set two passwords.
     */
    @Modifying
    @Query("delete from PasswordResetToken t where t.id = :id")
    int consume(@Param("id") UUID id);
}
