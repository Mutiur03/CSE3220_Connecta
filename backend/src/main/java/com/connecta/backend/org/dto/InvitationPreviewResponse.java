package com.connecta.backend.org.dto;

import com.connecta.backend.org.domain.Invitation;

public record InvitationPreviewResponse(String email, String organizationName, String role, String inviterName,
        boolean accountExists) {
    public static InvitationPreviewResponse from(Invitation invitation, boolean accountExists) {
        return new InvitationPreviewResponse(invitation.getEmail(), invitation.getOrganization().getName(),
                invitation.getRole().getName(), invitation.getInvitedBy().getFullName(), accountExists);
    }
}
