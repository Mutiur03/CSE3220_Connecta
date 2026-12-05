package com.connecta.backend.inbox.service;

import java.util.UUID;

public record AttachmentMirroredEvent(UUID organizationId, UUID conversationId) {
}
