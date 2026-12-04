package com.connecta.backend.inbox.service;

import java.util.UUID;

/**
 * Published (Observer) when a reply of the conversation reached SENT, FAILED or UNCERTAIN, so it no longer holds
 * back the replies behind it. {@link OutboundNextWaker} publishes the next one after the transaction commits: a
 * reply that was skipped while this one was in the way is not on the broker any more.
 */
public record OutboundHeadSettled(UUID conversationId) {
}
