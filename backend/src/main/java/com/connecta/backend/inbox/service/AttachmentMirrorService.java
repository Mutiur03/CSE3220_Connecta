package com.connecta.backend.inbox.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Keeps our own copy of media that arrived from Meta, because Meta's links expire. Not transactional: each
 * attachment is claimed, downloaded outside any transaction through {@link MediaDownloader} (Adapter), checked
 * against the attachment allow-list (type by magic bytes, of the attachment's kind) and saved by
 * {@link AttachmentMirrorStore}. A failure keeps the Meta URL and is logged by reason only (never the URL, which
 * can carry a token). A transient failure is retried by the sweep; a permanent one (see
 * {@link MediaDownloadFailure#isPermanent()}, and bytes of no allowed type) is given up, so the same large or
 * unusable file is never downloaded again. Attachments our agents sent have no source URL and are never
 * candidates.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AttachmentMirrorService {

    private final AttachmentMirrorStore store;
    private final MediaDownloader downloader;

    /** Copies the message's attachments (right after it was received). Returns how many were copied. */
    public int mirrorMessage(UUID organizationId, UUID messageId) {
        return mirrorAll(() -> store.pendingOfMessage(organizationId, messageId));
    }

    /** Copies one batch of the organization's pending attachments (after a history import). */
    public int mirrorPending(UUID organizationId) {
        return mirrorAll(() -> store.pending(organizationId));
    }

    /** Copies one batch of pending attachments of every organization (the retry sweep). */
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
            // The same bytes come back on every try, so this is permanent.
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
