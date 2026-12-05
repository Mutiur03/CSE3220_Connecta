package com.connecta.backend.inbox.service;

import java.util.UUID;

public record OutboundMessageQueued(UUID messageId, UUID conversationId) {
}
