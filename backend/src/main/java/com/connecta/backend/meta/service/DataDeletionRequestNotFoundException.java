package com.connecta.backend.meta.service;

/** The confirmation code was not issued by this server (unknown, altered or malformed). */
public class DataDeletionRequestNotFoundException extends RuntimeException {

    public DataDeletionRequestNotFoundException() {
        super("Data deletion request not found");
    }
}
