package com.connecta.backend.file.service;

public class StoredFileNotFoundException extends RuntimeException {
    public StoredFileNotFoundException() {
        super("File not found");
    }
}
