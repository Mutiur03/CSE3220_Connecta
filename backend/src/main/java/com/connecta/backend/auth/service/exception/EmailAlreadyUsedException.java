package com.connecta.backend.auth.service.exception;

public class EmailAlreadyUsedException extends RuntimeException {
    public EmailAlreadyUsedException() {
        super("An account with this email already exists");
    }
}
