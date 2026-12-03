package com.connecta.backend.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * HTTP timeouts for the Meta send and login calls (app.meta.http.*), read from META_HTTP_CONNECT_TIMEOUT and
 * META_HTTP_READ_TIMEOUT. connect-timeout bounds opening the connection; read-timeout bounds the wait for Meta's
 * answer once the request is sent. A missing, zero or negative value falls back to 5s and 20s.
 */
@ConfigurationProperties(prefix = "app.meta.http")
public record MetaHttpProperties(Duration connectTimeout, Duration readTimeout) {

    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(20);

    public MetaHttpProperties {
        connectTimeout = positive(connectTimeout) ? connectTimeout : DEFAULT_CONNECT_TIMEOUT;
        readTimeout = positive(readTimeout) ? readTimeout : DEFAULT_READ_TIMEOUT;
    }

    private static boolean positive(Duration value) {
        return value != null && !value.isNegative() && !value.isZero();
    }
}
