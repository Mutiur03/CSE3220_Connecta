package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record PublicUrlProperties(String publicBaseUrl, Duration signedFileUrlTtl) {
    static final Duration DEFAULT_SIGNED_FILE_URL_TTL = Duration.ofHours(1);

    public PublicUrlProperties {
        boolean usable = signedFileUrlTtl != null && !signedFileUrlTtl.isNegative() && !signedFileUrlTtl.isZero();
        signedFileUrlTtl = usable ? signedFileUrlTtl : DEFAULT_SIGNED_FILE_URL_TTL;
    }

    public String baseUrl() {
        return publicBaseUrl == null ? "" : publicBaseUrl.strip().replaceAll("/+$", "");
    }
}
