package com.connecta.backend.inbox.service;

public class AssigneeNotAvailableException extends RuntimeException {
    public AssigneeNotAvailableException() {
        super("This member is disabled and cannot take conversations");
    }
}
