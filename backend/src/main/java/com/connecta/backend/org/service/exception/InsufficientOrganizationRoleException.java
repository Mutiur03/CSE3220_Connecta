package com.connecta.backend.org.service.exception;

public class InsufficientOrganizationRoleException extends RuntimeException {
    public InsufficientOrganizationRoleException() {
        super("Your role in this organization does not allow this action");
    }
}
