package com.connecta.backend.user.service;

import java.util.UUID;

public class UserNotFoundException extends RuntimeException {
    public UserNotFoundException(UUID userId) {
        super("User " + userId + " not found");
    }
}
