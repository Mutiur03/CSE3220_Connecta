package com.connecta.backend.org.service.member.exception;

public class LastAdminException extends RuntimeException {
    public LastAdminException() {
        super("An organization must keep at least one ADMIN");
    }
}
