package com.connecta.backend.inbox.service.conversation;

import java.util.UUID;

public record ParticipantProfileUpdatedEvent(UUID organizationId, UUID conversationId) {
}
