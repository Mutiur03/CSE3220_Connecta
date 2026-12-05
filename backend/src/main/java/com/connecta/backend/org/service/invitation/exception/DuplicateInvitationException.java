package com.connecta.backend.org.service.invitation.exception;

public class DuplicateInvitationException extends RuntimeException {
    public DuplicateInvitationException() {
        super("This email already has a pending invitation to the organization");
    }
}
