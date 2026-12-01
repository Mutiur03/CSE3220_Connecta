package com.connecta.backend.inbox.service;

import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.meta.service.ChannelClientFactory;
import com.connecta.backend.meta.service.ChannelDeliveryUnknownException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Sends an agent's reply through the conversation's channel (Adapter chosen by Factory), then stores it. This
 * method is deliberately not transactional: the membership check and conversation load are one short read
 * transaction, the Meta call holds no database connection, and {@link OutgoingMessageRecorder} stores the
 * message in a second short transaction, only after Meta accepted it. The row carries Meta's message id, so
 * the webhook echo of the same message is skipped by {@link IncomingMessageService}. If the echo committed
 * first, its row is attributed to the sending agent instead of saving a duplicate. Any member (ADMIN or AGENT)
 * may send. {@link MessagingEligibilityService} decides first whether Meta allows a reply now; a refusal makes no
 * Meta call and stores nothing. A send Meta refused is stored as FAILED and one with an unknown outcome as PENDING
 * (see {@link OutgoingMessageRecorder}); the original exception is rethrown either way, so the API answer is the
 * same as without the record.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutgoingMessageService {

    private final ConversationDetailService conversations;
    private final MessagingEligibilityService eligibility;
    private final ChannelClientFactory channels;
    private final OutgoingMessageRecorder recorder;

    public MessageResponse send(String subject, UUID organizationId, UUID conversationId, String text) {
        Conversation conversation = conversations.find(subject, organizationId, conversationId);
        ReplyEligibility allowed = eligibility.requireReplyAllowed(conversation);
        String externalId;
        try {
            externalId = channels.forChannel(conversation.getChannel()).send(conversation, text, allowed);
        } catch (ChannelDeliveryUnknownException unknown) {
            OutgoingMessageRecorder.recordQuietly(() -> recorder.recordPending(subject, organizationId,
                    conversationId, text, List.of()), unknown);
            throw unknown;
        } catch (RuntimeException notSent) {
            OutgoingMessageRecorder.recordQuietly(() -> recorder.recordRefused(subject, organizationId,
                    conversationId, text, notSent), notSent);
            throw notSent;
        }
        try {
            return recorder.record(subject, organizationId, conversationId, externalId, text);
        } catch (DataIntegrityViolationException duplicate) {
            log.info("The webhook echo committed between the lookup and the save; attributing the stored row");
            return recorder.attributeStored(subject, organizationId, externalId).orElseThrow(() -> duplicate);
        }
    }
}
