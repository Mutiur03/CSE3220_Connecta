package com.connecta.backend.meta.service;

public class WebhookVerificationFailedException extends RuntimeException {
    public WebhookVerificationFailedException() {
        super("Webhook verification failed");
    }
}
