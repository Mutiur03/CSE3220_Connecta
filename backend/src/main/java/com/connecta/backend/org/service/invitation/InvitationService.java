package com.connecta.backend.org.service.invitation;

import com.connecta.backend.common.dto.PageResponse;
import com.connecta.backend.config.InvitationProperties;
import com.connecta.backend.org.domain.Invitation;
import com.connecta.backend.org.domain.Membership;
import com.connecta.backend.org.dto.AcceptInvitationRequest;
import com.connecta.backend.org.dto.CreateInvitationRequest;
import com.connecta.backend.org.dto.InvitationCreatedResponse;
import com.connecta.backend.org.dto.InvitationResponse;
import com.connecta.backend.org.dto.OrganizationResponse;
import com.connecta.backend.org.repository.InvitationRepository;
import com.connecta.backend.org.repository.MembershipRepository;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.TenantAccessService;
import com.connecta.backend.org.service.exception.InsufficientOrganizationRoleException;
import com.connecta.backend.org.service.invitation.exception.DuplicateInvitationException;
import com.connecta.backend.org.service.invitation.exception.InvitationNotFoundException;
import com.connecta.backend.org.service.member.exception.AlreadyMemberException;
import com.connecta.backend.user.domain.Role;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.service.UserService;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class InvitationService {
    private static final Sort NEWEST_FIRST = Sort.by("createdAt").descending().and(Sort.by("id"));

    private final InvitationRepository invitations;
    private final MembershipRepository memberships;
    private final UserService users;
    private final TenantAccessService tenants;
    private final ActiveCaller activeCaller;
    private final InvitationTokenGenerator tokens;
    private final InvitationProperties props;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    @Transactional
    public InvitationCreatedResponse create(String subject, UUID organizationId, CreateInvitationRequest request) {
        Membership inviter = tenants.requireRole(organizationId, activeCaller.load(subject).getId(), Roles.ADMIN);
        if (!tenants.hasAtLeast(inviter, request.role())) {
            throw new InsufficientOrganizationRoleException();
        }
        String email = User.normalizeEmail(request.email());
        rejectExistingMember(organizationId, email);
        if (invitations.existsByOrganizationIdAndEmailAndStatus(organizationId, email, Invitation.Status.PENDING)) {
            throw new DuplicateInvitationException();
        }

        InvitationTokenGenerator.Issued token = tokens.issue();
        Instant now = clock.instant();
        Invitation invitation = new Invitation(inviter.getOrganization(), email, users.findRole(request.role()),
                inviter.getUser(), token.hash(), now, now.plus(props.ttl()));
        try {
            invitation = invitations.saveAndFlush(invitation);
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateInvitationException();
        }
        events.publishEvent(new InvitationCreatedEvent(invitation.getId(), organizationId,
                inviter.getOrganization().getName(), inviter.getUser().getFullName(), email, request.role(),
                token.raw()));
        return new InvitationCreatedResponse(InvitationResponse.from(invitation), token.raw());
    }

    @Transactional(readOnly = true)
    public PageResponse<InvitationResponse> list(String subject, UUID organizationId, int page, int size) {
        tenants.requireRole(organizationId, activeCaller.load(subject).getId(), Roles.ADMIN);
        Page<Invitation> found =
                invitations.findByOrganizationId(organizationId, PageRequest.of(page, size, NEWEST_FIRST));
        return PageResponse.from(found, InvitationResponse::from);
    }

    @Transactional
    public void revoke(String subject, UUID organizationId, UUID invitationId) {
        tenants.requireRole(organizationId, activeCaller.load(subject).getId(), Roles.ADMIN);
        Invitation invitation = invitations.findByIdAndOrganizationId(invitationId, organizationId)
                .orElseThrow(InvitationNotFoundException::new);
        invitation.revoke();
    }

    @Transactional
    public OrganizationResponse accept(String subject, AcceptInvitationRequest request) {
        User invitee = activeCaller.load(subject);
        Invitation invitation = invitations.findByTokenHash(tokens.hash(request.token()))
                .filter(found -> found.getEmail().equals(invitee.getEmail()))
                .orElseThrow(InvitationNotFoundException::new);
        UUID organizationId = invitation.getOrganization().getId();
        if (tenants.isMember(organizationId, invitee.getId())) {
            throw new AlreadyMemberException();
        }
        invitation.accept(clock);
        try {
            Membership membership = memberships.saveAndFlush(
                    new Membership(invitation.getOrganization(), invitee, invitation.getRole()));
            return OrganizationResponse.from(membership);
        } catch (DataIntegrityViolationException e) {
            throw new AlreadyMemberException();
        }
    }

    private void rejectExistingMember(UUID organizationId, String email) {
        boolean alreadyMember = users.findByEmail(email)
                .filter(existing -> tenants.isMember(organizationId, existing.getId()))
                .isPresent();
        if (alreadyMember) {
            throw new AlreadyMemberException();
        }
    }
}
