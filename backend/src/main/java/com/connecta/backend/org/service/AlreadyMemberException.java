package com.connecta.backend.org.service;

public class AlreadyMemberException extends RuntimeException {
    public AlreadyMemberException() {
        super("This user is already a member of the organization");
    }
}
