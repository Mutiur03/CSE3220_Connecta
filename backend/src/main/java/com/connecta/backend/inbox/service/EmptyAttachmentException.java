package com.connecta.backend.inbox.service;

public class EmptyAttachmentException extends RuntimeException {
    public EmptyAttachmentException() {
        super("The file is empty.");
    }
}
