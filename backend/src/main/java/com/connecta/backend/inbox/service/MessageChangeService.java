package com.connecta.backend.inbox.service;

import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.meta.service.MessageChange;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies a Meta edit or unsend to the message one organization stored: an edit replaces the body with the new
 * text, an unsend with {@link MessageChange#UNSENT}. Attachment rows are kept (an unsent message shows the label,
 * its media stays stored for the record). An unsent message is never edited back. The message is looked up by
 * organization and Meta message id, so another tenant's row is never touched; a message the organization does not
 * have is ignored. Only a real change publishes a {@link MessageReceivedEvent}, so open inboxes refresh and a
 * repeated delivery does nothing.
 */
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
