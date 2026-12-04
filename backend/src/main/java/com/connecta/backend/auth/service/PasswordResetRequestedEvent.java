package com.connecta.backend.auth.service;

import java.util.UUID;

/**
 * Published when a reset link is issued. It carries the raw token so a listener can email it; it lives in
 * memory only, and {@link #toString()} leaves the token out so it cannot reach a log.
 */
public record PasswordResetRequestedEvent(UUID userId, String email, String fullName, String token) {

    @Override
    public String toString() {
        return "PasswordResetRequestedEvent[userId=" + userId + "]";
    }
}
