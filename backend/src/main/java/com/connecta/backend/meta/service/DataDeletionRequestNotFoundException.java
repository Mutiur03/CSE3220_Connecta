package com.connecta.backend.meta.service;

public class DataDeletionRequestNotFoundException extends RuntimeException {
    public DataDeletionRequestNotFoundException() {
        super("Data deletion request not found");
    }
}
