package com.connecta.backend.meta.service;

public class InvalidOAuthStateException extends RuntimeException {
    public InvalidOAuthStateException() {
        super("Invalid or expired authorization state");
    }
}
