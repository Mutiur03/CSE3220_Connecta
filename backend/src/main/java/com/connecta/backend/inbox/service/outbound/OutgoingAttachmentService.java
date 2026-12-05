package com.connecta.backend.inbox.service.outbound;

import com.connecta.backend.file.service.StoredFileService;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.service.conversation.ConversationDetailService;
import com.connecta.backend.meta.service.channel.AttachmentChannelClientFactory;
import com.connecta.backend.meta.service.channel.ChannelClientFactory;
import com.connecta.backend.meta.service.channel.exception.UnsupportedAttachmentException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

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

    private void deleteUnqueued(UUID organizationId, UUID fileId, RuntimeException notQueued) {
        try {
            files.delete(organizationId, fileId);
        } catch (RuntimeException cleanup) {
            log.warn("Could not delete an unqueued attachment file", cleanup);
            notQueued.addSuppressed(cleanup);
        }
    }
}
