package com.connecta.backend.inbox.service.media;

import com.connecta.backend.inbox.service.outbound.AttachmentType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class AttachmentMirrorService {
    private final AttachmentMirrorStore store;
    private final MediaDownloader downloader;

    public int mirrorMessage(UUID organizationId, UUID messageId) {
        return mirrorAll(() -> store.pendingOfMessage(organizationId, messageId));
    }

    public int mirrorPending(UUID organizationId) {
        return mirrorAll(() -> store.pending(organizationId));
    }

    public int mirrorPending() {
        return mirrorAll(store::pending);
    }

    private int mirrorAll(Supplier<List<MirrorCandidate>> candidates) {
        int copied = 0;
        for (MirrorCandidate candidate : candidates.get()) {
            if (mirror(candidate)) {
                copied++;
            }
        }
        return copied;
    }

    private boolean mirror(MirrorCandidate candidate) {
        if (!store.claim(candidate)) {
            return false;
        }
        try {
            return copy(candidate);
        } catch (RuntimeException e) {
            log.warn("Attachment {} not copied: {}", candidate.attachmentId(), e.getClass().getSimpleName());
            return false;
        }
    }

    private boolean copy(MirrorCandidate candidate) {
        DownloadedMedia media;
        try {
            media = downloader.download(candidate.sourceUrl());
        } catch (MediaDownloadException e) {
            failed(candidate, e.reason());
            return false;
        }
        Optional<AttachmentType> type = AttachmentType.resolve(media.contentType(), candidate.kind(), media.bytes());
        if (type.isEmpty()) {
            log.info("Attachment {} not copied, given up: unsupported type (declared {}, kind {}, {} bytes)",
                    candidate.attachmentId(), media.contentType(), candidate.kind(), media.bytes().length);
            store.giveUp(candidate);
            return false;
        }
        return store.saveCopy(candidate, media.bytes(), type.get().contentType());
    }

    private void failed(MirrorCandidate candidate, MediaDownloadFailure reason) {
        if (reason.isPermanent()) {
            log.info("Attachment {} not copied, given up: {}", candidate.attachmentId(), reason);
            store.giveUp(candidate);
        } else {
            log.info("Attachment {} not copied, will retry: {}", candidate.attachmentId(), reason);
        }
    }
}
