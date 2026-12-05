package com.connecta.backend.org.repository;

import com.connecta.backend.org.domain.AgentAvailability;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

public interface AgentAvailabilityRepository extends JpaRepository<AgentAvailability, UUID> {
    Optional<AgentAvailability> findByMembershipIdAndOrganizationId(UUID membershipId, UUID organizationId);

    @Modifying
    @Query(value = """
            insert into agent_availability (organization_id, membership_id, assignable, updated_at)
            values (:organizationId, :membershipId, false, now())
            on conflict (membership_id) do nothing
            """, nativeQuery = true)
    void insertIfAbsent(@Param("organizationId") UUID organizationId, @Param("membershipId") UUID membershipId);

    @EntityGraph(attributePaths = "membership")
    List<AgentAvailability> findByOrganizationIdAndMembershipIdIn(UUID organizationId, Collection<UUID> membershipIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select a from AgentAvailability a join a.membership m join m.user u
            where a.organization.id = :organizationId
              and a.assignable = true
              and u.enabled = true
            order by a.lastAssignedAt asc nulls first, a.id asc
            limit 1
            """)
    List<AgentAvailability> lockNextAvailable(@Param("organizationId") UUID organizationId);
}
