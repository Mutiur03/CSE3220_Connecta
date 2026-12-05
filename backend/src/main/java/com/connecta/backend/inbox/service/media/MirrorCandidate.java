package com.connecta.backend.inbox.service.media;

import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.MessageAttachment;
import java.util.UUID;

public record MirrorCandidate(UUID attachmentId, UUID organizationId, AttachmentKind kind, String sourceUrl,
        String fileName) {
    static MirrorCandidate from(MessageAttachment attachment) {
        return new MirrorCandidate(attachment.getId(), attachment.getOrganization().getId(), attachment.getKind(),
                attachment.getSourceUrl(), attachment.getFileName());
    }
}
