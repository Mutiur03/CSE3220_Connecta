package com.connecta.backend.org.domain;

public class InvitationAlreadyAcceptedException extends RuntimeException {
    public InvitationAlreadyAcceptedException() {
        super("This invitation has already been accepted");
    }
}
