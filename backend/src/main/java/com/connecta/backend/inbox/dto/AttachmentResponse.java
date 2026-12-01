package com.connecta.backend.inbox.dto;

import com.connecta.backend.file.service.StoredFileService;
import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.MessageAttachment;
import java.util.UUID;

/**
 * One attachment of a message as the API returns it. When we hold the file ({@code fileId}), members read it at
 * {@code /api/organizations/{organizationId}/files/{fileId}} and {@code url} is null; otherwise {@code url} is the
 * provider's link (Meta's CDN, signed and expiring, or an instagram.com page). Older rows that stored an unsigned
 * link to our files endpoint are read as that file. File name and content type are null when unknown.
 */
public record AttachmentResponse(UUID id, AttachmentKind kind, String url, UUID fileId, String fileName,
        String contentType) {

    public static AttachmentResponse from(MessageAttachment attachment) {
        UUID fileId = attachment.getStoredFileId() != null ? attachment.getStoredFileId()
                : StoredFileService.fileIdOf(attachment.getUrl()).orElse(null);
        return new AttachmentResponse(attachment.getId(), attachment.getKind(),
                fileId == null ? attachment.getUrl() : null, fileId, attachment.getFileName(),
                attachment.getContentType());
    }
}
