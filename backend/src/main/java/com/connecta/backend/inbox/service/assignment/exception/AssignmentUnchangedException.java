package com.connecta.backend.inbox.service.assignment.exception;

public class AssignmentUnchangedException extends RuntimeException {
    public AssignmentUnchangedException() {
        super("The conversation is already assigned to this member");
    }
}
