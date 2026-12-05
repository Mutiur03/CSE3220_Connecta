package com.connecta.backend.org.repository;

import com.connecta.backend.org.domain.AvailabilityInterval;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AvailabilityIntervalRepository extends JpaRepository<AvailabilityInterval, UUID> {
    Optional<AvailabilityInterval> findByMembershipIdAndOrganizationIdAndEndedAtIsNull(
            UUID membershipId, UUID organizationId);

    List<AvailabilityInterval> findByMembershipUserIdAndEndedAtIsNull(UUID userId);

    @Modifying
    @Query("""
            update AvailabilityInterval i set i.endedAt = coalesce(i.lastSeenAt, i.startedAt)
            where i.endedAt is null""")
    int closeAllOpenAtLastSeen();

    @Modifying
    @Query("""
            update AvailabilityInterval i set i.lastSeenAt = :seenAt
            where i.membership.id in :membershipIds and i.endedAt is null""")
    int touchOpen(@Param("membershipIds") Collection<UUID> membershipIds, @Param("seenAt") Instant seenAt);

    @EntityGraph(attributePaths = "membership")
    @Query("""
            select i from AvailabilityInterval i
            where i.organization.id = :organizationId and i.membership.id in :membershipIds
              and i.startedAt < :to and (i.endedAt is null or i.endedAt > :from)""")
    List<AvailabilityInterval> findOverlapping(@Param("organizationId") UUID organizationId,
            @Param("membershipIds") Collection<UUID> membershipIds, @Param("from") Instant from,
            @Param("to") Instant to);
}
