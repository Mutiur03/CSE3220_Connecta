package com.connecta.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

@ConfigurationProperties(prefix = "app.meta")
public record MetaProperties(String appId, String appSecret, String graphVersion, String configId,
        String baseUrl, String tokenEncryptionKey, String graphBaseUrl) {
    static final String DEFAULT_GRAPH_VERSION = "v27.0";
    static final String DEFAULT_GRAPH_BASE_URL = "https://graph.facebook.com/";

    @ConstructorBinding
    public MetaProperties {
        graphVersion = notBlank(graphVersion) ? graphVersion : DEFAULT_GRAPH_VERSION;
        graphBaseUrl = notBlank(graphBaseUrl) ? withTrailingSlash(graphBaseUrl) : DEFAULT_GRAPH_BASE_URL;
    }

    public MetaProperties(String appId, String appSecret, String graphVersion, String configId, String baseUrl,
            String tokenEncryptionKey) {
        this(appId, appSecret, graphVersion, configId, baseUrl, tokenEncryptionKey, null);
    }

    private static String withTrailingSlash(String url) {
        return url.endsWith("/") ? url : url + "/";
    }

    public boolean configured() {
        return notBlank(appId) && notBlank(appSecret) && notBlank(configId) && notBlank(baseUrl);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
