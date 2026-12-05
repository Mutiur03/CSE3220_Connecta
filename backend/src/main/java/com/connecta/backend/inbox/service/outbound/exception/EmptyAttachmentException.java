package com.connecta.backend.inbox.service.outbound.exception;

public class EmptyAttachmentException extends RuntimeException {
    public EmptyAttachmentException() {
        super("The file is empty.");
    }
}
