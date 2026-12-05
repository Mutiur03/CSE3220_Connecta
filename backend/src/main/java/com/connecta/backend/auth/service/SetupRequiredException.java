package com.connecta.backend.auth.service;

public class SetupRequiredException extends RuntimeException {
    public SetupRequiredException() {
        super("Setup is required before accounts can be created");
    }
}
