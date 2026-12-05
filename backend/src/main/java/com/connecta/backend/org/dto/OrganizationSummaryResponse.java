package com.connecta.backend.org.dto;

import com.connecta.backend.org.repository.OrganizationSummary;
import java.time.Instant;
import java.util.UUID;

public record OrganizationSummaryResponse(UUID id, String name, String slug, long memberCount, Instant createdAt) {
    public static OrganizationSummaryResponse from(OrganizationSummary summary) {
        return new OrganizationSummaryResponse(summary.getId(), summary.getName(), summary.getSlug(),
                summary.getMemberCount(), summary.getCreatedAt());
    }
}
