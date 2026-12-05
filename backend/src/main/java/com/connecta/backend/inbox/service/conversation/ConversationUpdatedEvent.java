package com.connecta.backend.inbox.service.conversation;

import java.util.UUID;

public record ConversationUpdatedEvent(UUID organizationId, UUID conversationId) {
}
