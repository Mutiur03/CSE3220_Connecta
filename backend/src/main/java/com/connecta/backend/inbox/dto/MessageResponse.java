package com.connecta.backend.inbox.dto;

import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.domain.MessageStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record MessageResponse(
        UUID id,
        MessageDirection direction,
        MessageStatus status,
        MessageFailureReason failureReason,
        String text,
        Instant sentAt,
        UUID senderId,
        String senderName,
        List<AttachmentResponse> attachments) {
    public MessageResponse {
        attachments = attachments == null ? List.of() : List.copyOf(attachments);
    }

    public static MessageResponse from(Message message, List<MessageAttachment> attachments,
            Instant linksExpireBefore) {
        List<AttachmentResponse> files = attachments.stream()
                .map(attachment -> AttachmentResponse.from(attachment, linksExpireBefore)).toList();
        if (message.getDirection() == MessageDirection.OUTBOUND) {
            var agent = message.getSentByUser();
            return new MessageResponse(message.getId(), message.getDirection(), message.getStatus(),
                    message.getFailureReason(), message.getBody(), message.getSentAt(),
                    agent == null ? null : agent.getId(), agent == null ? null : agent.getFullName(), files);
        }
        var customer = message.getSenderParticipant();
        return new MessageResponse(message.getId(), message.getDirection(), message.getStatus(),
                message.getFailureReason(), message.getBody(), message.getSentAt(),
                customer == null ? null : customer.getId(), customer == null ? null : customer.getDisplayName(), files);
    }
}
