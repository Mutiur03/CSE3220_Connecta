package com.connecta.backend.org.service;

import com.connecta.backend.org.domain.Membership;
import com.connecta.backend.org.repository.MembershipRepository;
import com.connecta.backend.org.service.exception.InsufficientOrganizationRoleException;
import com.connecta.backend.org.service.member.exception.NotAMemberException;
import com.connecta.backend.user.domain.Roles;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TenantAccessService {
    private final MembershipRepository memberships;

    private final RoleHierarchy roleHierarchy;

    @Transactional(readOnly = true)
    public Membership requireMembership(UUID organizationId, UUID userId) {
        return memberships.findByOrganizationIdAndUserId(organizationId, userId)
                .orElseThrow(NotAMemberException::new);
    }

    @Transactional(readOnly = true)
    public Membership requireRole(UUID organizationId, UUID userId, String requiredRole) {
        Membership membership = requireMembership(organizationId, userId);
        if (!hasAtLeast(membership, requiredRole)) {
            throw new InsufficientOrganizationRoleException();
        }
        return membership;
    }

    @Transactional(readOnly = true)
    public boolean isMember(UUID organizationId, UUID userId) {
        return memberships.findByOrganizationIdAndUserId(organizationId, userId).isPresent();
    }

    public boolean hasAtLeast(Membership membership, String requiredRole) {
        String held = Roles.AUTHORITY_PREFIX + membership.getRole().getName();
        String required = Roles.AUTHORITY_PREFIX + requiredRole;
        return roleHierarchy.getReachableGrantedAuthorities(List.of(new SimpleGrantedAuthority(held))).stream()
                .anyMatch(authority -> required.equals(authority.getAuthority()));
    }
}
