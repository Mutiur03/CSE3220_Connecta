package com.connecta.backend.inbox.service;

import java.util.UUID;

public record AssignmentChangedEvent(UUID organizationId, UUID conversationId, UUID assigneeMembershipId) {
}
