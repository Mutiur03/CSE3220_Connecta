package com.connecta.backend.setup.service;

public class SetupAlreadyCompleteException extends RuntimeException {
    public SetupAlreadyCompleteException() {
        super("Setup is already complete");
    }
}
