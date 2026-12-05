package com.connecta.backend.file.service.exception;

public class StoredFileNotFoundException extends RuntimeException {
    public StoredFileNotFoundException() {
        super("File not found");
    }
}
