package com.connecta.backend.realtime.service.session;

import java.time.Instant;
import java.util.UUID;

public record RealtimeGrant(UUID organizationId, UUID userId, Instant expiresAt, UUID sessionId) {
    public RealtimeGrant(UUID organizationId, UUID userId, Instant expiresAt) {
        this(organizationId, userId, expiresAt, null);
    }
}
