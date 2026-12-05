package com.connecta.backend.org.service.member.exception;

public class NotAMemberException extends RuntimeException {
    public NotAMemberException() {
        super("Organization not found");
    }
}
