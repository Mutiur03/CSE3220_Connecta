package com.connecta.backend.auth.service;

/** The reset link is unknown, expired or already used. One message for all three, so nothing is revealed. */
public class InvalidPasswordResetTokenException extends RuntimeException {

    public InvalidPasswordResetTokenException() {
        super("This password reset link is invalid or has expired");
    }
}
