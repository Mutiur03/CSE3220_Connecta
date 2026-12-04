package com.connecta.backend.inbox.service;

import java.time.Instant;
import java.util.UUID;

/**
 * Published (Observer) when a reply goes back to QUEUED to be tried again at {@code dueAt}.
 * {@link OutboundRetryScheduler} publishes it to the broker at that moment, after the transaction commits, so a
 * retry does not wait for the sweeper's next pass.
 */
public record OutboundRetryScheduled(UUID messageId, UUID conversationId, Instant dueAt) {
}
