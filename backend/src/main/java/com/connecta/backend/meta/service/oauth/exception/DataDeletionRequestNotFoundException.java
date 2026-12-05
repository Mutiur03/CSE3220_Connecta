package com.connecta.backend.meta.service.oauth.exception;

public class DataDeletionRequestNotFoundException extends RuntimeException {
    public DataDeletionRequestNotFoundException() {
        super("Data deletion request not found");
    }
}
