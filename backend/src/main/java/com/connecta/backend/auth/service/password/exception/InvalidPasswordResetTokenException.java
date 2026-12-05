package com.connecta.backend.auth.service.password.exception;

public class InvalidPasswordResetTokenException extends RuntimeException {
    public InvalidPasswordResetTokenException() {
        super("This password reset link is invalid or has expired");
    }
}
