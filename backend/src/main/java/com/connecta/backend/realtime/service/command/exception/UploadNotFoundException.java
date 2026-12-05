package com.connecta.backend.realtime.service.command.exception;

public class UploadNotFoundException extends RuntimeException {
    public UploadNotFoundException() {
        super("Upload the file again");
    }
}
