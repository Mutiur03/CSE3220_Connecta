package com.connecta.backend.inbox.service;

public class AssignmentStrategyNotFoundException extends RuntimeException {
    public AssignmentStrategyNotFoundException(AssignmentMode mode) {
        super("No assignment strategy for mode " + mode);
    }
}
