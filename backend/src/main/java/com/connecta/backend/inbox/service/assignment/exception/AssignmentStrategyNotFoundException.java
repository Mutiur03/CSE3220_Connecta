package com.connecta.backend.inbox.service.assignment.exception;

import com.connecta.backend.inbox.service.assignment.AssignmentMode;

public class AssignmentStrategyNotFoundException extends RuntimeException {
    public AssignmentStrategyNotFoundException(AssignmentMode mode) {
        super("No assignment strategy for mode " + mode);
    }
}
