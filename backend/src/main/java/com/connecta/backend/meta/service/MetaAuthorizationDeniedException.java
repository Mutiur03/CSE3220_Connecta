package com.connecta.backend.meta.service;

public class MetaAuthorizationDeniedException extends RuntimeException {
    public MetaAuthorizationDeniedException() {
        super("The Meta login was cancelled");
    }
}
