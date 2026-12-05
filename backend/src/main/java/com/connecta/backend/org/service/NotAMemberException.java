package com.connecta.backend.org.service;

public class NotAMemberException extends RuntimeException {
    public NotAMemberException() {
        super("Organization not found");
    }
}
