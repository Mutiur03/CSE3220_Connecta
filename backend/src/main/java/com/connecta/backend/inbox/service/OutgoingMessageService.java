package com.connecta.backend.inbox.service;

import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.meta.service.ChannelClientFactory;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Accepts an agent's reply: the checks that can be answered at once, then the reply is stored as QUEUED and the
 * outbound queue sends it later (see {@link OutboundMessageConsumer}). Any member (ADMIN or AGENT) may send.
 * {@link MessagingEligibilityService} decides first whether Meta allows a reply now, and the channel adapter says
 * whether a send can start at all (account connected, token readable and not rejected). A refusal stores nothing and
 * Meta is never called here, so a slow or throttled Meta cannot hold the request. Not transactional: the reads and
 * the store are short transactions of their own ({@link OutgoingMessageRecorder}).
 *
 * <p>A send may carry a {@code clientMessageId}, the sender's own name for the reply. Sending it again (a retry
 * after a lost answer, a reconnect) returns the stored reply and queues nothing. That lookup comes after the
 * membership check and before the rate limit and the eligibility checks, so a repeat of an accepted send is never
 * refused for things that changed after it was accepted.
 */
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

    /** Two sends with one id at the same moment: the unique index lets one in, the other gets the stored reply. */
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
