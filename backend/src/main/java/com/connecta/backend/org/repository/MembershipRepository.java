package com.connecta.backend.org.repository;

import com.connecta.backend.org.domain.Membership;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface MembershipRepository extends JpaRepository<Membership, UUID> {
    @EntityGraph(attributePaths = {"organization", "role"})
    List<Membership> findAllByUserId(UUID userId);

    @EntityGraph(attributePaths = {"organization", "role"})
    Page<Membership> findByUserId(UUID userId, Pageable pageable);

    @EntityGraph(attributePaths = {"organization", "role"})
    Optional<Membership> findByOrganizationIdAndUserId(UUID organizationId, UUID userId);

    @EntityGraph(attributePaths = {"user", "role"})
    Page<Membership> findByOrganizationId(UUID organizationId, Pageable pageable);

    @EntityGraph(attributePaths = {"user", "role"})
    Optional<Membership> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Membership> findByOrganizationIdAndRoleName(UUID organizationId, String roleName);
}
