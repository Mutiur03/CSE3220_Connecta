package com.connecta.backend.org.repository;

import java.time.Instant;
import java.util.UUID;

public interface OrganizationSummary {
    UUID getId();

    String getName();

    String getSlug();

    long getMemberCount();

    Instant getCreatedAt();
}
