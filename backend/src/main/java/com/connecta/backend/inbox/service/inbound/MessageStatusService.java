package com.connecta.backend.inbox.service.inbound;

import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.meta.service.webhook.StatusReceipt;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class MessageStatusService {
    static final Duration WATERMARK_TOLERANCE = Duration.ofSeconds(5);

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final ApplicationEventPublisher publisher;

    @Transactional
    public void apply(UUID organizationId, StatusReceipt receipt) {
        conversations.findByOrganizationIdAndChannelAndExternalThreadId(organizationId,
                        IncomingMessageService.channelOf(receipt.channel()), receipt.peerId())
                .ifPresentOrElse(conversation -> advance(organizationId, conversation, receipt),
                        () -> log.debug("Ignoring a receipt for a conversation the organization does not have"));
    }

    private void advance(UUID organizationId, Conversation conversation, StatusReceipt receipt) {
        upTo(organizationId, conversation, receipt).ifPresent(until -> {
            int changed = messages.advanceOutbound(organizationId, conversation.getId(),
                    MessageStatus.advanceableByReceiptTo(receipt.status()), receipt.status(), until);
            if (changed > 0) {
                publisher.publishEvent(MessageStatusChangedEvent.ofReceipt(organizationId, conversation.getId(),
                        receipt.status(), until));
            }
        });
    }

    private Optional<Instant> upTo(UUID organizationId, Conversation conversation, StatusReceipt receipt) {
        if (receipt.watermark() != null) {
            return Optional.of(receipt.watermark().plus(WATERMARK_TOLERANCE));
        }
        return messages.findByOrganizationIdAndExternalMessageId(organizationId, receipt.externalMessageId())
                .filter(message -> message.getConversation().getId().equals(conversation.getId()))
                .map(Message::getSentAt);
    }
}
