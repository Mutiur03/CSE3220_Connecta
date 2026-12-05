package com.connecta.backend.meta.service.webhook.exception;

public class WebhookVerificationFailedException extends RuntimeException {
    public WebhookVerificationFailedException() {
        super("Webhook verification failed");
    }
}
