package com.connecta.backend.analytics.repository;

import java.util.UUID;

public record AgentMetricsRow(
        UUID membershipId,
        String name,
        String role,
        long assigned,
        long resolved,
        long openNow,
        long repliesSent,
        long availableSeconds,
        Long medianFirstResponseSeconds) {
}
