package com.connecta.backend.meta.service;

public class InvalidSignedRequestException extends RuntimeException {
    public InvalidSignedRequestException() {
        super("Invalid signed_request");
    }
}
