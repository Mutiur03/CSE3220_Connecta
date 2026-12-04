package com.connecta.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(
        // A raw token is 43 URL-safe characters; the cap only stops absurd bodies.
        @NotBlank @Size(max = 128) String token,
        // Same limits as RegisterRequest: 72 is BCrypt's input limit.
        @NotBlank @Size(min = 8, max = 72) String newPassword) {
}
