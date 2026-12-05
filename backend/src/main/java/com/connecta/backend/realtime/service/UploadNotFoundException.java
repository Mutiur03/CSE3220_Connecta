package com.connecta.backend.realtime.service;

/** The upload slot is unknown, expired, someone else's, or holds no file yet. Answered with INVALID (or 404). */
public class UploadNotFoundException extends RuntimeException {

    public UploadNotFoundException() {
        super("Upload the file again");
    }
}
