package com.connecta.backend.inbox.service.media;

import java.util.UUID;

public record AttachmentMirroredEvent(UUID organizationId, UUID conversationId) {
}
