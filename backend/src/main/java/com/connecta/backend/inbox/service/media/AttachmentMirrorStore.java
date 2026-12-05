package com.connecta.backend.inbox.service.media;

import com.connecta.backend.config.AttachmentMirrorProperties;
import com.connecta.backend.file.service.StoredFileService;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.repository.MessageAttachmentRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AttachmentMirrorStore {
    private final MessageAttachmentRepository attachments;
    private final StoredFileService files;
    private final AttachmentMirrorProperties settings;
    private final ApplicationEventPublisher publisher;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<MirrorCandidate> pendingOfMessage(UUID organizationId, UUID messageId) {
        return toCandidates(attachments.findMirrorPendingOfMessage(organizationId, messageId));
    }

    @Transactional(readOnly = true)
    public List<MirrorCandidate> pending() {
        Instant now = clock.instant();
        return toCandidates(attachments.findMirrorPending(now.minus(settings.mirrorMaxAge()),
                now.minus(settings.mirrorRetryAfter()), Limit.of(settings.mirrorBatchSize())));
    }

    @Transactional(readOnly = true)
    public List<MirrorCandidate> pending(UUID organizationId) {
        Instant now = clock.instant();
        return toCandidates(attachments.findMirrorPending(organizationId, now.minus(settings.mirrorMaxAge()),
                now.minus(settings.mirrorRetryAfter()), Limit.of(settings.mirrorBatchSize())));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claim(MirrorCandidate candidate) {
        Instant now = clock.instant();
        return attachments.claimMirror(candidate.attachmentId(), candidate.organizationId(), now,
                now.minus(settings.mirrorRetryAfter())) == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean saveCopy(MirrorCandidate candidate, byte[] bytes, String contentType) {
        MessageAttachment attachment = attachments
                .findForMirrorUpdate(candidate.attachmentId(), candidate.organizationId()).orElse(null);
        if (attachment == null || attachment.isMirrored()) {
            return false;
        }
        UUID fileId = files.store(candidate.organizationId(), bytes, contentType, candidate.fileName());
        attachment.storedAs(fileId);
        publisher.publishEvent(new AttachmentMirroredEvent(candidate.organizationId(),
                attachment.getMessage().getConversation().getId()));
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void giveUp(MirrorCandidate candidate) {
        attachments.findForMirrorUpdate(candidate.attachmentId(), candidate.organizationId())
                .filter(attachment -> !attachment.isMirrored())
                .ifPresent(MessageAttachment::giveUpMirror);
    }

    private static List<MirrorCandidate> toCandidates(List<MessageAttachment> found) {
        return found.stream().map(MirrorCandidate::from).toList();
    }
}
