package com.connecta.backend.inbox.service;

import java.util.UUID;

/** A conversation's status or read state changed; open inboxes update its row and the unread count. */
public record ConversationUpdatedEvent(UUID organizationId, UUID conversationId) {
}
