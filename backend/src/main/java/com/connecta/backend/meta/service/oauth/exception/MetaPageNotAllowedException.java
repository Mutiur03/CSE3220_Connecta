package com.connecta.backend.meta.service.oauth.exception;

public class MetaPageNotAllowedException extends RuntimeException {
    public MetaPageNotAllowedException() {
        super("One or more pages are not part of the Meta authorization");
    }
}
