package com.connecta.backend.org.service;

import java.util.UUID;

public record OrganizationDeletedEvent(UUID organizationId) {
}
