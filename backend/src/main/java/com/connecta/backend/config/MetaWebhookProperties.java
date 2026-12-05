package com.connecta.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.meta.webhook")
public record MetaWebhookProperties(String verifyToken) {
    public boolean configured() {
        return verifyToken != null && !verifyToken.isBlank();
    }
}
