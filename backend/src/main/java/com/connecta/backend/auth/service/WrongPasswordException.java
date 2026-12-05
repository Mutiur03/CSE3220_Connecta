package com.connecta.backend.auth.service;

public class WrongPasswordException extends RuntimeException {
    public WrongPasswordException() {
        super("The current password is incorrect");
    }
}
