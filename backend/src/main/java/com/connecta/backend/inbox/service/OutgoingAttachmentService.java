package com.connecta.backend.inbox.service;

import com.connecta.backend.file.service.StoredFileService;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.meta.service.AttachmentChannelClientFactory;
import com.connecta.backend.meta.service.ChannelClientFactory;
import com.connecta.backend.meta.service.UnsupportedAttachmentException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Accepts an agent's file: the checks that can be answered at once, the file is stored, then the reply is stored as
 * QUEUED with its attachment and the outbound queue sends it later (see {@link OutboundMessageConsumer}). Same
 * shape as {@link OutgoingMessageService}: not transactional, Meta is never called here.
 * {@link MessagingEligibilityService} decides first whether Meta allows a reply now and the channel adapter says
 * whether a send can start, so a refusal stores nothing. The file is checked (size, type by declared type and magic
 * bytes, channel support) before anything is stored, then kept by {@link StoredFileService} so Meta can fetch it
 * from a short-lived signed URL when the queue sends. The file stays until the send is final: the consumer deletes
 * it only when the send failed for good, and keeps it on success and on an unknown outcome (Meta may still fetch
 * it). The message is labelled ({@code [Photo]} ...) and carries its attachment. Any member (ADMIN or AGENT) may
 * send.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutgoingAttachmentService {

    private final ConversationDetailService conversations;
    private final MessagingEligibilityService eligibility;
    private final AttachmentValidator validator;
    private final ChannelClientFactory textChannels;
    private final AttachmentChannelClientFactory channels;
    private final StoredFileService files;
    private final OutgoingMessageRecorder recorder;

    public MessageResponse send(String subject, UUID organizationId, UUID conversationId, AttachmentUpload upload) {
        Conversation conversation = conversations.find(subject, organizationId, conversationId);
        eligibility.requireReplyAllowed(conversation);
        AttachmentType type = validator.validate(upload.bytes(), upload.contentType());
        if (!channels.forChannel(conversation.getChannel()).supports(type.kind())) {
            throw new UnsupportedAttachmentException();
        }
        textChannels.forChannel(conversation.getChannel()).requireSendable(conversation);
        String fileName = StoredFileService.safeFileName(upload.fileName());
        UUID fileId = files.store(organizationId, upload.bytes(), type.contentType(), fileName);
        try {
            OutgoingAttachment attachment = new OutgoingAttachment(type.kind(), files.publicUrl(fileId), fileName,
                    type.contentType(), fileId);
            return recorder.recordQueued(subject, organizationId, conversationId, type.kind().label(),
                    List.of(attachment));
        } catch (RuntimeException notQueued) {
            deleteUnqueued(organizationId, fileId, notQueued);
            throw notQueued;
        }
    }

    /** Nothing was queued, so nothing may keep the file. A failed cleanup is attached to the original failure. */
    private void deleteUnqueued(UUID organizationId, UUID fileId, RuntimeException notQueued) {
        try {
            files.delete(organizationId, fileId);
        } catch (RuntimeException cleanup) {
            log.warn("Could not delete an unqueued attachment file", cleanup);
            notQueued.addSuppressed(cleanup);
        }
    }
}
