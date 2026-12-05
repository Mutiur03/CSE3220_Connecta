package com.connecta.backend.org.service.member;

import com.connecta.backend.common.dto.PageResponse;
import com.connecta.backend.org.domain.Membership;
import com.connecta.backend.org.dto.MemberResponse;
import com.connecta.backend.org.repository.MembershipRepository;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.TenantAccessService;
import com.connecta.backend.org.service.exception.InsufficientOrganizationRoleException;
import com.connecta.backend.org.service.member.exception.LastAdminException;
import com.connecta.backend.org.service.member.exception.MemberNotFoundException;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.service.UserService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MemberService {
    private static final Sort BY_NAME = Sort.by("user.fullName").ascending().and(Sort.by("id"));

    private final MembershipRepository memberships;
    private final UserService users;
    private final TenantAccessService tenants;
    private final ActiveCaller activeCaller;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public PageResponse<MemberResponse> list(String subject, UUID organizationId, int page, int size) {
        tenants.requireMembership(organizationId, activeCaller.load(subject).getId());
        Page<Membership> found =
                memberships.findByOrganizationId(organizationId, PageRequest.of(page, size, BY_NAME));
        return PageResponse.from(found, MemberResponse::from);
    }

    @Transactional
    public MemberResponse changeRole(String subject, UUID organizationId, UUID membershipId, String roleName) {
        Membership caller = tenants.requireRole(organizationId, activeCaller.load(subject).getId(), Roles.ADMIN);
        Membership target = findMember(organizationId, membershipId);
        requireCeiling(caller, target);
        if (!tenants.hasAtLeast(caller, roleName)) {
            throw new InsufficientOrganizationRoleException();
        }
        if (tenants.hasAtLeast(target, Roles.ADMIN) && !roleName.equals(Roles.ADMIN)) {
            requireAnotherAdmin(organizationId);
        }
        target.changeRole(users.findRole(roleName));
        return MemberResponse.from(target);
    }

    @Transactional
    public void remove(String subject, UUID organizationId, UUID membershipId) {
        UUID callerId = activeCaller.load(subject).getId();
        Membership self = tenants.requireMembership(organizationId, callerId);
        Membership target = self.getId().equals(membershipId)
                ? self
                : managedMember(organizationId, callerId, membershipId);
        if (tenants.hasAtLeast(target, Roles.ADMIN)) {
            requireAnotherAdmin(organizationId);
        }
        memberships.delete(target);
        events.publishEvent(new MemberRemovedEvent(organizationId, target.getUser().getId()));
    }

    private Membership managedMember(UUID organizationId, UUID callerId, UUID membershipId) {
        Membership caller = tenants.requireRole(organizationId, callerId, Roles.ADMIN);
        Membership target = findMember(organizationId, membershipId);
        requireCeiling(caller, target);
        return target;
    }

    public Membership findMember(UUID organizationId, UUID membershipId) {
        return memberships.findByIdAndOrganizationId(membershipId, organizationId)
                .orElseThrow(MemberNotFoundException::new);
    }

    private void requireCeiling(Membership caller, Membership target) {
        if (!tenants.hasAtLeast(caller, target.getRole().getName())) {
            throw new InsufficientOrganizationRoleException();
        }
    }

    private void requireAnotherAdmin(UUID organizationId) {
        if (memberships.findByOrganizationIdAndRoleName(organizationId, Roles.ADMIN).size() <= 1) {
            throw new LastAdminException();
        }
    }
}
