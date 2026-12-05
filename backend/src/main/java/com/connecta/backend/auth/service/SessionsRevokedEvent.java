package com.connecta.backend.auth.service;

import java.util.UUID;

public record SessionsRevokedEvent(UUID userId, UUID onlySessionId, UUID exceptSessionId) {
}
