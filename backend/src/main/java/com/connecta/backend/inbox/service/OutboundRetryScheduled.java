package com.connecta.backend.inbox.service;

import java.time.Instant;
import java.util.UUID;

public record OutboundRetryScheduled(UUID messageId, UUID conversationId, Instant dueAt) {
}
