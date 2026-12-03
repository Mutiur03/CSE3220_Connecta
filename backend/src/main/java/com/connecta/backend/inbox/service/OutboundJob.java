package com.connecta.backend.inbox.service;

import com.connecta.backend.inbox.domain.AttachmentKind;
import java.util.UUID;

/**
 * One claimed reply, as the consumer needs it to call Meta. {@code attempt} counts this claim (1 for the first
 * Meta call). A text reply has no attachment ({@code attachmentKind} and {@code attachmentFileId} are null).
 */
public record OutboundJob(UUID messageId, UUID organizationId, UUID conversationId, String text, int attempt,
        AttachmentKind attachmentKind, UUID attachmentFileId) {

    public boolean hasAttachment() {
        return attachmentKind != null;
    }
}
