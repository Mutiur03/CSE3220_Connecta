package com.connecta.backend.file.service.exception;

public class PublicBaseUrlMissingException extends RuntimeException {
    public PublicBaseUrlMissingException() {
        super("Attachments cannot be sent: the server's public address (PUBLIC_BASE_URL) is not configured.");
    }
}
