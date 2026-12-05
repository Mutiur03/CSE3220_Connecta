package com.connecta.backend.org.service.invitation;

import java.util.UUID;

public record InvitationCreatedEvent(UUID invitationId, UUID organizationId, String organizationName,
        String inviterName, String email, String role, String token) {
    @Override
    public String toString() {
        return "InvitationCreatedEvent[invitationId=" + invitationId + ", organizationId=" + organizationId + "]";
    }
}
