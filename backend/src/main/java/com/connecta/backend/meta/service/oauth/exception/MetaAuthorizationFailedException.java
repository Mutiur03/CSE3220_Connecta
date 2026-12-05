package com.connecta.backend.meta.service.oauth.exception;

public class MetaAuthorizationFailedException extends RuntimeException {
    public MetaAuthorizationFailedException(String message, Throwable cause) {
        super(message, cause);
    }

    public MetaAuthorizationFailedException(String message) {
        super(message);
    }
}
