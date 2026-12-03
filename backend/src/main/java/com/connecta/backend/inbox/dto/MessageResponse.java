package com.connecta.backend.inbox.dto;

import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.domain.MessageStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One message as the API returns it. The sender is the customer for an inbound message and the agent for
 * an outbound one; both are null once that row has been removed. {@code attachments} is never null; a message
 * sent with only attachments keeps a label such as {@code [Photo]} as its text. {@code status} is meaningful for
 * outbound messages ({@code QUEUED}, {@code SENDING}, {@code UNCERTAIN}, {@code SENT}, {@code DELIVERED}, {@code READ},
 * {@code FAILED}); inbound ones
 * are always {@code SENT}. {@code failureReason} is set only when the status is {@code FAILED}.
 */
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

    /** {@code linksExpireBefore}: see {@link AttachmentResponse#from}. */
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
