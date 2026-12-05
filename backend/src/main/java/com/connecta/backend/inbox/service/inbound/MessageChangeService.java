package com.connecta.backend.inbox.service.inbound;

import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.meta.service.webhook.MessageChange;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class MessageChangeService {
    private final MessageRepository messages;
    private final ApplicationEventPublisher publisher;

    @Transactional
    public void apply(UUID organizationId, MessageChange change) {
        messages.findByOrganizationIdAndExternalMessageId(organizationId, change.externalMessageId())
                .ifPresentOrElse(message -> applyTo(organizationId, message, change),
                        () -> log.debug("Ignoring a {} of a message the organization does not have", change.kind()));
    }

    private void applyTo(UUID organizationId, Message message, MessageChange change) {
        if (MessageChange.UNSENT.equals(message.getBody()) || !message.correctBody(change.body())) {
            return;
        }
        Conversation conversation = message.getConversation();
        publisher.publishEvent(new MessageReceivedEvent(organizationId, conversation.getId(),
                message.getId(), conversation.getChannel(), message.getDirection(), false));
    }
}
