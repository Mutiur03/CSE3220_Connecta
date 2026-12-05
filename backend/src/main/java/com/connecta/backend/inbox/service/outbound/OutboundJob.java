package com.connecta.backend.inbox.service.outbound;

import com.connecta.backend.inbox.domain.AttachmentKind;
import java.time.Instant;
import java.util.UUID;

public record OutboundJob(UUID messageId, UUID organizationId, UUID conversationId, String text, int attempt,
        AttachmentKind attachmentKind, UUID attachmentFileId, Instant queuedAt) {
    public OutboundJob(UUID messageId, UUID organizationId, UUID conversationId, String text, int attempt,
            AttachmentKind attachmentKind, UUID attachmentFileId) {
        this(messageId, organizationId, conversationId, text, attempt, attachmentKind, attachmentFileId, null);
    }

    public boolean hasAttachment() {
        return attachmentKind != null;
    }
}
