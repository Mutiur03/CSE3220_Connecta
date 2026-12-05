package com.connecta.backend.inbox.service;

import java.util.UUID;

public record ConversationUpdatedEvent(UUID organizationId, UUID conversationId) {
}
