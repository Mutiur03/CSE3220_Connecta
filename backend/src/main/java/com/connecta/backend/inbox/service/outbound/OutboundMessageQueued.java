package com.connecta.backend.inbox.service.outbound;

import java.util.UUID;

public record OutboundMessageQueued(UUID messageId, UUID conversationId) {
}
