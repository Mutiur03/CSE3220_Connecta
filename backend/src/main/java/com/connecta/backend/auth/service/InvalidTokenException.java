package com.connecta.backend.auth.service;

public class InvalidTokenException extends RuntimeException {
    public InvalidTokenException() {
        this("Invalid or expired refresh token");
    }

    protected InvalidTokenException(String message) {
        super(message);
    }
}
