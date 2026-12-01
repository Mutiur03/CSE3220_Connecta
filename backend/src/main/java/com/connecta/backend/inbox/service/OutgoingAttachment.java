package com.connecta.backend.inbox.service;

import com.connecta.backend.inbox.domain.AttachmentKind;
import java.util.UUID;

/**
 * The attachment of a sent message, as the recorder stores it: its kind, the signed link Meta fetched, name, content
 * type and our stored file (members read it through the files route).
 */
public record OutgoingAttachment(AttachmentKind kind, String url, String fileName, String contentType,
        UUID storedFileId) {
}
