package com.connecta.backend.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.mail")
public record MailProperties(String host, int port, String username, String password, boolean starttls,
        @NotBlank String from, @NotBlank String frontendUrl) {
    public boolean smtpConfigured() {
        return host != null && !host.isBlank();
    }
}
