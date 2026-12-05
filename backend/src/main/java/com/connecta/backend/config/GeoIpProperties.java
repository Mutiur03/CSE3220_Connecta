package com.connecta.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.geoip")
public record GeoIpProperties(String databasePath) {
    public boolean configured() {
        return databasePath != null && !databasePath.isBlank();
    }
}
