package com.connecta.backend.inbox.service.outbound;

import com.connecta.backend.config.HumanAgentProperties;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.meta.service.channel.exception.MessagingWindowClosedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MessagingEligibilityService {
    static final Duration STANDARD_WINDOW = Duration.ofHours(24);

    static final Duration HUMAN_AGENT_WINDOW = Duration.ofDays(7);

    private static final String CLOSED_DETAIL = "The customer last wrote too long ago, so Meta no longer allows a "
            + "reply. It is allowed again after the customer writes.";
    private static final String NO_CUSTOMER_MESSAGE_DETAIL = "The customer has not written yet. Meta allows a "
            + "reply only after the customer writes.";

    private final MessageRepository messages;
    private final HumanAgentProperties humanAgent;
    private final Clock clock;

    @Transactional(readOnly = true)
    public ReplyWindow evaluate(Conversation conversation) {
        return messages.findLatestSentAt(conversation.getOrganization().getId(), conversation.getId(),
                        MessageDirection.INBOUND)
                .map(lastCustomerMessage -> windowAfter(lastCustomerMessage, conversation))
                .orElse(ReplyWindow.NO_CUSTOMER_MESSAGE);
    }

    @Transactional(readOnly = true)
    public ReplyEligibility requireReplyAllowed(Conversation conversation) {
        ReplyEligibility eligibility = evaluate(conversation).eligibility();
        return switch (eligibility) {
            case STANDARD, HUMAN_AGENT -> eligibility;
            case CLOSED -> throw new MessagingWindowClosedException(CLOSED_DETAIL);
            case NO_CUSTOMER_MESSAGE -> throw new MessagingWindowClosedException(NO_CUSTOMER_MESSAGE_DETAIL);
        };
    }

    private ReplyWindow windowAfter(Instant lastCustomerMessage, Conversation conversation) {
        Instant now = clock.instant();
        Instant standardEnd = lastCustomerMessage.plus(STANDARD_WINDOW);
        if (!now.isAfter(standardEnd)) {
            return new ReplyWindow(ReplyEligibility.STANDARD, standardEnd);
        }
        Instant humanAgentEnd = lastCustomerMessage.plus(HUMAN_AGENT_WINDOW);
        if (humanAgent.approved(conversation.getChannel()) && !now.isAfter(humanAgentEnd)) {
            return new ReplyWindow(ReplyEligibility.HUMAN_AGENT, humanAgentEnd);
        }
        return ReplyWindow.CLOSED;
    }
}
