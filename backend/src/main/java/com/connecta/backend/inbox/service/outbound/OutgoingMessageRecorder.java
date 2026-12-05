package com.connecta.backend.inbox.service.outbound;

import com.connecta.backend.config.AttachmentMirrorProperties;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageAttachmentRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.inbox.service.conversation.ConversationNotFoundException;
import com.connecta.backend.inbox.service.inbound.MessageReceivedEvent;
import com.connecta.backend.inbox.service.outbound.exception.ClientMessageIdReusedException;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.user.domain.User;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OutgoingMessageRecorder {
    public static final Duration ECHO_MATCH_WINDOW = Duration.ofMinutes(5);

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final MessageAttachmentRepository attachments;
    private final ActiveCaller activeCaller;
    private final ApplicationEventPublisher publisher;
    private final Clock clock;
    private final AttachmentMirrorProperties settings;

    @Transactional
    public MessageResponse recordQueued(String subject, UUID organizationId, UUID conversationId, String body,
            List<OutgoingAttachment> sent) {
        return recordQueued(subject, organizationId, conversationId, body, sent, null);
    }

    @Transactional
    public MessageResponse recordQueued(String subject, UUID organizationId, UUID conversationId, String body,
            List<OutgoingAttachment> sent, String clientMessageId) {
        User agent = activeCaller.load(subject);
        Conversation conversation = conversations.findByIdAndOrganizationId(conversationId, organizationId)
                .orElseThrow(ConversationNotFoundException::new);
        Instant now = clock.instant();
        Message saved = messages.saveAndFlush(Message.queuedOutbound(conversation, agent, body, now, clientMessageId));
        List<MessageAttachment> files = saveAttachments(saved, sent);
        conversation.recordMessageAt(now);
        conversation.markRead();
        publisher.publishEvent(new MessageReceivedEvent(organizationId, conversationId, saved.getId(),
                conversation.getChannel(), saved.getDirection(), false));
        publisher.publishEvent(new OutboundMessageQueued(saved.getId(), conversationId));
        return MessageResponse.from(saved, files, now.minus(settings.mirrorMaxAge()));
    }

    @Transactional(readOnly = true)
    public Optional<MessageResponse> replay(UUID userId, UUID organizationId, UUID conversationId,
            String clientMessageId) {
        return messages.findByOrganizationIdAndClientMessageId(organizationId, clientMessageId).map(existing -> {
            boolean same = existing.getConversation().getId().equals(conversationId)
                    && existing.getSentByUser() != null && existing.getSentByUser().getId().equals(userId);
            if (!same) {
                throw new ClientMessageIdReusedException();
            }
            return MessageResponse.from(existing, List.of(), clock.instant().minus(settings.mirrorMaxAge()));
        });
    }

    private List<MessageAttachment> saveAttachments(Message message, List<OutgoingAttachment> sent) {
        if (sent.isEmpty()) {
            return List.of();
        }
        return attachments.saveAll(sent.stream().map(file -> stored(message, file)).toList());
    }

    private static MessageAttachment stored(Message message, OutgoingAttachment file) {
        MessageAttachment attachment = new MessageAttachment(message, file.kind(), file.url(), file.fileName(),
                file.contentType());
        if (file.storedFileId() != null) {
            attachment.storedAs(file.storedFileId());
        }
        return attachment;
    }
}
