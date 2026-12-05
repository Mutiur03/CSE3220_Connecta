package com.connecta.backend.auth.service.password.exception;

public class WrongPasswordException extends RuntimeException {
    public WrongPasswordException() {
        super("The current password is incorrect");
    }
}
