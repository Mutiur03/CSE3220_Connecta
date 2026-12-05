package com.connecta.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.frontend")
public record FrontendProperties(String url) {
    public String baseUrl() {
        return url == null ? "" : url.replaceAll("/+$", "");
    }
}
