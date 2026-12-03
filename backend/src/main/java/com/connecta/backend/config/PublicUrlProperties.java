package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * This backend's public address (app.public-base-url, from PUBLIC_BASE_URL), used to build absolute links that an
 * outside system such as Meta must fetch. Blank means not configured: features that need such a link refuse.
 * Such a link to a stored file is signed and stops working after app.signed-file-url-ttl (default 1 hour).
 */
@ConfigurationProperties(prefix = "app")
public record PublicUrlProperties(String publicBaseUrl, Duration signedFileUrlTtl) {

    static final Duration DEFAULT_SIGNED_FILE_URL_TTL = Duration.ofHours(1);

    public PublicUrlProperties {
        boolean usable = signedFileUrlTtl != null && !signedFileUrlTtl.isNegative() && !signedFileUrlTtl.isZero();
        signedFileUrlTtl = usable ? signedFileUrlTtl : DEFAULT_SIGNED_FILE_URL_TTL;
    }

    /** The address without a trailing slash, or an empty string when not configured. */
    public String baseUrl() {
        return publicBaseUrl == null ? "" : publicBaseUrl.strip().replaceAll("/+$", "");
    }
}
