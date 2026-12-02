package com.connecta.backend.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class MetaRateLimitPropertiesTests {

    @Test
    void outOfRangeOrMissingValuesFallBackToTheDefaults() {
        MetaRateLimitProperties p = new MetaRateLimitProperties(150, Duration.ZERO, null);

        assertEquals(90, p.appUsageThreshold());
        assertEquals(Duration.ofMinutes(5), p.baseBackoff());
        assertEquals(Duration.ofHours(1), p.maxBackoff());
    }

    @Test
    void aCapBelowTheBaseIsRaisedToTheDefaultCap() {
        MetaRateLimitProperties p = new MetaRateLimitProperties(50, Duration.ofMinutes(2), Duration.ofMinutes(1));

        assertEquals(50, p.appUsageThreshold());
        assertEquals(Duration.ofMinutes(2), p.baseBackoff());
        assertEquals(Duration.ofHours(1), p.maxBackoff());
    }
}
