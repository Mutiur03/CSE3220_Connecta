package com.connecta.backend.inbox.service;

import java.util.UUID;

/**
 * Published (Observer) inside the transaction that stores a QUEUED reply; {@link OutboundMessagePublisher} puts the
 * message id on the broker only after that transaction commits, so the consumer never looks for a row that is not
 * there yet.
 */
public record OutboundMessageQueued(UUID messageId, UUID conversationId) {
}
