package com.connecta.backend.auth.dto;

public record TokenResponse(
        String tokenType,
        String accessToken,
        long expiresIn,
        String refreshToken,
        UserResponse user) {
    public static final String BEARER = "Bearer";
}
