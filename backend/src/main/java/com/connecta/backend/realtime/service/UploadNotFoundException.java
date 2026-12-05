package com.connecta.backend.realtime.service;

public class UploadNotFoundException extends RuntimeException {
    public UploadNotFoundException() {
        super("Upload the file again");
    }
}
