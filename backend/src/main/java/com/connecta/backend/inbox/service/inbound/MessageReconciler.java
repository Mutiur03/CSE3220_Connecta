package com.connecta.backend.inbox.service.inbound;

import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.repository.MessageAttachmentRepository;
import com.connecta.backend.meta.service.webhook.NormalizedAttachment;
import com.connecta.backend.meta.service.webhook.NormalizedMessage;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class MessageReconciler {
    private final MessageAttachmentRepository attachments;

    public boolean reconcile(Message stored, NormalizedMessage fromMeta) {
        if (NormalizedMessage.DISAPPEARING_PHOTO.equals(stored.getBody())) {
            return false;
        }
        boolean bodyCorrected = !isBareFallbackLabel(fromMeta) && stored.correctBody(fromMeta.text());
        boolean attachmentsAdded = addMissingAttachments(stored, fromMeta.attachments());
        return bodyCorrected || attachmentsAdded;
    }

    private static boolean isBareFallbackLabel(NormalizedMessage fromMeta) {
        return fromMeta.attachments().isEmpty() && AttachmentKind.FILE.label().equals(fromMeta.text());
    }

    private boolean addMissingAttachments(Message stored, List<NormalizedAttachment> fromMeta) {
        if (fromMeta.isEmpty()) {
            return false;
        }
        List<MessageAttachment> held = attachments
                .findByMessage(stored.getOrganization().getId(), List.of(stored.getId()))
                .getOrDefault(stored.getId(), List.of());
        Set<String> knownUrls = knownUrls(held);
        List<MessageAttachment> missing = fromMeta.stream()
                .filter(file -> !knownUrls.contains(file.url()))
                .limit(Math.max(0, fromMeta.size() - held.size()))
                .map(file -> MessageAttachment.fromProvider(stored, file.kind(), file.url(), file.fileName(),
                        file.contentType()))
                .toList();
        if (missing.isEmpty()) {
            return false;
        }
        attachments.saveAll(missing);
        return true;
    }

    private static Set<String> knownUrls(List<MessageAttachment> held) {
        Set<String> urls = new HashSet<>();
        for (MessageAttachment attachment : held) {
            urls.add(attachment.getUrl());
            if (attachment.getSourceUrl() != null) {
                urls.add(attachment.getSourceUrl());
            }
        }
        return urls;
    }
}
