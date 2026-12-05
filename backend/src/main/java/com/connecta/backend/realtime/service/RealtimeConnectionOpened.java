package com.connecta.backend.realtime.service;

import java.util.UUID;

public record RealtimeConnectionOpened(UUID userId, UUID organizationId) {
}
