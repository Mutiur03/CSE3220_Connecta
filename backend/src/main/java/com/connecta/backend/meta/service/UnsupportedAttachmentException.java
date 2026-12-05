package com.connecta.backend.meta.service;

public class UnsupportedAttachmentException extends RuntimeException {
    public UnsupportedAttachmentException() {
        super("This channel cannot deliver this kind of file. Send a photo, video or audio instead.");
    }
}
