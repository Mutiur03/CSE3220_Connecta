package com.connecta.backend.org.service.member;

import java.util.UUID;

public record MemberRemovedEvent(UUID organizationId, UUID userId) {
}
