package com.connecta.backend.realtime.service;

import java.util.UUID;

public record RealtimeConnectionClosed(UUID userId, UUID organizationId) {
}
