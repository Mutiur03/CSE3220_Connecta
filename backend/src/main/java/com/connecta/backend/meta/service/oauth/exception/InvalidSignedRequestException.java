package com.connecta.backend.meta.service.oauth.exception;

public class InvalidSignedRequestException extends RuntimeException {
    public InvalidSignedRequestException() {
        super("Invalid signed_request");
    }
}
