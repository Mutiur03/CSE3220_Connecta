package com.connecta.backend.user.service;

public class UserProtectedException extends RuntimeException {
    public UserProtectedException() {
        super("The system owner cannot be disabled");
    }
}
