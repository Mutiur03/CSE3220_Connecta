package com.connecta.backend.realtime.service;

import java.time.Instant;
import java.util.UUID;

/**
 * What a redeemed ticket proves: this user may listen to this organization until the ticket would have expired.
 * {@code sessionId} is the sign-in session the ticket was asked for with (null for an access token issued before
 * sessions existed); revoking that session closes the socket and ends its sends.
 */
public record RealtimeGrant(UUID organizationId, UUID userId, Instant expiresAt, UUID sessionId) {

    public RealtimeGrant(UUID organizationId, UUID userId, Instant expiresAt) {
        this(organizationId, userId, expiresAt, null);
    }
}
