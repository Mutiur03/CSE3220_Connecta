package com.connecta.backend.inbox.dto;

import com.connecta.backend.file.service.StoredFileService;
import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.MessageAttachment;
import java.time.Instant;
import java.util.UUID;

public record AttachmentResponse(UUID id, AttachmentKind kind, String url, UUID fileId, String fileName,
        String contentType, boolean available) {
    public AttachmentResponse(UUID id, AttachmentKind kind, String url, UUID fileId, String fileName,
            String contentType) {
        this(id, kind, url, fileId, fileName, contentType, true);
    }

    public static AttachmentResponse from(MessageAttachment attachment, Instant linksExpireBefore) {
        UUID fileId = attachment.getStoredFileId() != null ? attachment.getStoredFileId()
                : StoredFileService.fileIdOf(attachment.getUrl()).orElse(null);
        boolean available = fileId != null || attachment.getKind() == AttachmentKind.LINK
                || attachment.getCreatedAt() == null || attachment.getCreatedAt().isAfter(linksExpireBefore);
        return new AttachmentResponse(attachment.getId(), attachment.getKind(),
                fileId == null ? attachment.getUrl() : null, fileId, attachment.getFileName(),
                attachment.getContentType(), available);
    }
}
