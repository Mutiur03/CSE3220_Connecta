package com.connecta.backend.user.service.exception;

public class RoleNotSeededException extends RuntimeException {
    public RoleNotSeededException(String roleName) {
        super("Role " + roleName + " is not seeded");
    }
}
