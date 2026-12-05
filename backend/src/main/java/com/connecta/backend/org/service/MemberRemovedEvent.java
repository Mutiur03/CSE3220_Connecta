package com.connecta.backend.org.service;

import java.util.UUID;

public record MemberRemovedEvent(UUID organizationId, UUID userId) {
}
