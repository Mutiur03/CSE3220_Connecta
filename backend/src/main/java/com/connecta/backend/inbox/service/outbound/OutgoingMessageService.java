package com.connecta.backend.inbox.service.outbound;

import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.service.conversation.ConversationDetailService;
import com.connecta.backend.meta.service.channel.ChannelClientFactory;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class OutgoingMessageService {
    private final ConversationDetailService conversations;
    private final MessagingEligibilityService eligibility;
    private final ChannelClientFactory channels;
    private final OutgoingMessageRecorder recorder;
    private final SendRateLimiter rateLimiter;

    public MessageResponse send(String subject, UUID organizationId, UUID conversationId, String text) {
        return send(subject, organizationId, conversationId, text, null);
    }

    public MessageResponse send(String subject, UUID organizationId, UUID conversationId, String text,
            String clientMessageId) {
        Conversation conversation = conversations.find(subject, organizationId, conversationId);
        UUID userId = UUID.fromString(subject);
        if (clientMessageId != null) {
            var repeat = recorder.replay(userId, organizationId, conversationId, clientMessageId);
            if (repeat.isPresent()) {
                return repeat.get();
            }
        }
        rateLimiter.acquire(userId);
        eligibility.requireReplyAllowed(conversation);
        channels.forChannel(conversation.getChannel()).requireSendable(conversation);
        return store(subject, userId, organizationId, conversationId, text, clientMessageId);
    }

    private MessageResponse store(String subject, UUID userId, UUID organizationId, UUID conversationId, String text,
            String clientMessageId) {
        try {
            return recorder.recordQueued(subject, organizationId, conversationId, text, List.of(), clientMessageId);
        } catch (DataIntegrityViolationException e) {
            if (clientMessageId == null) {
                throw e;
            }
            return recorder.replay(userId, organizationId, conversationId, clientMessageId).orElseThrow(() -> e);
        }
    }
}
