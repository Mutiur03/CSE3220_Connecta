package com.connecta.backend.meta.service;

/** Meta's signed_request is malformed or its signature does not match either app secret. */
public class InvalidSignedRequestException extends RuntimeException {

    public InvalidSignedRequestException() {
        super("Invalid signed_request");
    }
}
