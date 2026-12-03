package com.connecta.backend.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class MetaHttpPropertiesTests {

    @Test
    void missingZeroOrNegativeTimeoutsFallBackToFiveAndTwentySeconds() {
        MetaHttpProperties missing = new MetaHttpProperties(null, null);
        MetaHttpProperties invalid = new MetaHttpProperties(Duration.ZERO, Duration.ofSeconds(-1));

        assertEquals(Duration.ofSeconds(5), missing.connectTimeout());
        assertEquals(Duration.ofSeconds(20), missing.readTimeout());
        assertEquals(Duration.ofSeconds(5), invalid.connectTimeout());
        assertEquals(Duration.ofSeconds(20), invalid.readTimeout());
    }

    @Test
    void explicitTimeoutsAreKept() {
        MetaHttpProperties http = new MetaHttpProperties(Duration.ofSeconds(2), Duration.ofSeconds(9));

        assertEquals(Duration.ofSeconds(2), http.connectTimeout());
        assertEquals(Duration.ofSeconds(9), http.readTimeout());
    }
}
