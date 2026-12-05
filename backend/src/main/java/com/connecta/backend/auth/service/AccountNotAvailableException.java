package com.connecta.backend.auth.service;

public class AccountNotAvailableException extends RuntimeException {
    public AccountNotAvailableException() {
        super("Account is not available");
    }
}
