package com.connecta.backend.inbox.dto;

import com.connecta.backend.file.service.StoredFileService;
import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.MessageAttachment;
import java.time.Instant;
import java.util.UUID;

/**
 * One attachment of a message as the API returns it. When we hold the file ({@code fileId}), members read it at
 * {@code /api/organizations/{organizationId}/files/{fileId}} and {@code url} is null; otherwise {@code url} is the
 * provider's link (Meta's CDN, signed and expiring, or an instagram.com page). Older rows that stored an unsigned
 * link to our files endpoint are read as that file. File name and content type are null when unknown.
 * {@code available} is false for media we never copied that is older than the mirror's maximum age
 * (app.attachments.mirror-max-age): its Meta link has expired, so the client shows a notice instead of loading it.
 */
public record AttachmentResponse(UUID id, AttachmentKind kind, String url, UUID fileId, String fileName,
        String contentType, boolean available) {

    /** An attachment that can be shown. */
    public AttachmentResponse(UUID id, AttachmentKind kind, String url, UUID fileId, String fileName,
            String contentType) {
        this(id, kind, url, fileId, fileName, contentType, true);
    }

    /** {@code linksExpireBefore}: provider media created before this instant is no longer available. */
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
