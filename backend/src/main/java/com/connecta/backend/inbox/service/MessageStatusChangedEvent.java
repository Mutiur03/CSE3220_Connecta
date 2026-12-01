package com.connecta.backend.inbox.service;

import java.util.UUID;

/**
 * Published (Observer) when a receipt moved the status of outbound messages in a conversation, once per
 * conversation, so open threads reload. Listeners react after commit.
 */
public record MessageStatusChangedEvent(UUID organizationId, UUID conversationId) {
}
