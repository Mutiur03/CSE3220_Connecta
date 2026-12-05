package com.connecta.backend.auth.service.exception;

public class SetupRequiredException extends RuntimeException {
    public SetupRequiredException() {
        super("Setup is required before accounts can be created");
    }
}
