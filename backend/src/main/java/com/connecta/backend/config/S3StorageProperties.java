package com.connecta.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.storage.s3")
public record S3StorageProperties(String endpoint, String region, String bucket, String accessKeyId,
        String secretAccessKey, boolean pathStyleAccess, String publicBaseUrl, boolean required) {
    static final String DEFAULT_REGION = "us-east-1";

    public S3StorageProperties {
        region = notBlank(region) ? region : DEFAULT_REGION;
    }

    public boolean configured() {
        return notBlank(bucket) && notBlank(accessKeyId) && notBlank(secretAccessKey) && notBlank(publicBaseUrl);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
