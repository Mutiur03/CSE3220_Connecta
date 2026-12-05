package com.connecta.backend.auth.service.password;

import java.util.UUID;

public record PasswordResetRequestedEvent(UUID userId, String email, String fullName, String token) {
    @Override
    public String toString() {
        return "PasswordResetRequestedEvent[userId=" + userId + "]";
    }
}
