package com.connecta.backend.auth.service;

import java.util.UUID;

/**
 * Sign-in sessions of a user were revoked (logout, "sign out this device", log out elsewhere, a password change).
 * {@code onlySessionId} names the one session, or is null for all of the user's; {@code exceptSessionId} is a session
 * that stays. The live socket closes the matching connections, so a revoked session cannot keep sending.
 */
public record SessionsRevokedEvent(UUID userId, UUID onlySessionId, UUID exceptSessionId) {
}
