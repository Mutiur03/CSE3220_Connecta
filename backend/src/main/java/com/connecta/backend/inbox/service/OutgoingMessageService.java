package com.connecta.backend.inbox.service;

import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.meta.service.ChannelClientFactory;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Accepts an agent's reply: the checks that can be answered at once, then the reply is stored as QUEUED and the
 * outbound queue sends it later (see {@link OutboundMessageConsumer}). Any member (ADMIN or AGENT) may send.
 * {@link MessagingEligibilityService} decides first whether Meta allows a reply now, and the channel adapter says
 * whether a send can start at all (account connected, token readable and not rejected). A refusal stores nothing and
 * Meta is never called here, so a slow or throttled Meta cannot hold the request. Not transactional: the reads and
 * the store are short transactions of their own ({@link OutgoingMessageRecorder}).
 */
@Service
@RequiredArgsConstructor
public class OutgoingMessageService {

    private final ConversationDetailService conversations;
    private final MessagingEligibilityService eligibility;
    private final ChannelClientFactory channels;
    private final OutgoingMessageRecorder recorder;

    public MessageResponse send(String subject, UUID organizationId, UUID conversationId, String text) {
        Conversation conversation = conversations.find(subject, organizationId, conversationId);
        eligibility.requireReplyAllowed(conversation);
        channels.forChannel(conversation.getChannel()).requireSendable(conversation);
        return recorder.recordQueued(subject, organizationId, conversationId, text, List.of());
    }
}
