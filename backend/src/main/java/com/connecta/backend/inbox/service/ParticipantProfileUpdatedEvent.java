package com.connecta.backend.inbox.service;

import java.util.UUID;

public record ParticipantProfileUpdatedEvent(UUID organizationId, UUID conversationId) {
}
