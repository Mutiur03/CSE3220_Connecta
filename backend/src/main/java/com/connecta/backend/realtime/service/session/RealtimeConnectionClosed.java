package com.connecta.backend.realtime.service.session;

import java.util.UUID;

public record RealtimeConnectionClosed(UUID userId, UUID organizationId) {
}
