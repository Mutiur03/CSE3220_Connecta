package com.connecta.backend.org.domain;

public class InvitationNotAcceptableException extends RuntimeException {
    public InvitationNotAcceptableException() {
        super("This invitation has expired or was revoked");
    }
}
