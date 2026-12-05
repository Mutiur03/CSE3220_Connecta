package com.connecta.backend.meta.service.oauth.exception;

public class MetaAuthorizationDeniedException extends RuntimeException {
    public MetaAuthorizationDeniedException() {
        super("The Meta login was cancelled");
    }
}
