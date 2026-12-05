package com.connecta.backend.realtime.service.session;

import java.util.UUID;

public record RealtimeConnectionOpened(UUID userId, UUID organizationId) {
}
