package com.connecta.backend.config;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Password reset settings (app.password-reset.*). The ttl is how long an emailed link works. */
@Validated
@ConfigurationProperties(prefix = "app.password-reset")
public record PasswordResetProperties(@NotNull Duration ttl) {
}
