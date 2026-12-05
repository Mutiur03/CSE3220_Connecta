package com.connecta.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.attachments")
public record AttachmentProperties(long maxBytes) {
    static final long DEFAULT_MAX_BYTES = 8L * 1024 * 1024;

    public AttachmentProperties {
        maxBytes = maxBytes > 0 ? maxBytes : DEFAULT_MAX_BYTES;
    }
}
