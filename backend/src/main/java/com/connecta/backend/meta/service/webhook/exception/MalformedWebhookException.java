package com.connecta.backend.meta.service.webhook.exception;

public class MalformedWebhookException extends RuntimeException {
    public MalformedWebhookException() {
        super("Webhook body is not valid JSON");
    }
}
