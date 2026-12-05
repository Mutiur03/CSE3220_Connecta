package com.connecta.backend.inbox.service.outbound;

import com.connecta.backend.inbox.domain.AttachmentKind;
import java.util.UUID;

public record OutgoingAttachment(AttachmentKind kind, String url, String fileName, String contentType,
        UUID storedFileId) {
}
