package com.connecta.backend.realtime.service.listener;

import com.connecta.backend.inbox.service.assignment.AssignmentChangedEvent;
import com.connecta.backend.inbox.service.media.AttachmentMirroredEvent;
import com.connecta.backend.inbox.service.conversation.ConversationUpdatedEvent;
import com.connecta.backend.inbox.service.inbound.HistoryImportedEvent;
import com.connecta.backend.inbox.service.conversation.MessageLookupService;
import com.connecta.backend.inbox.service.inbound.MessageReceivedEvent;
import com.connecta.backend.inbox.service.inbound.MessageStatusChangedEvent;
import com.connecta.backend.realtime.dto.RealtimeEnvelope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;
import com.connecta.backend.realtime.service.session.RealtimeSessionRegistry;

@Component
@RequiredArgsConstructor
@Slf4j
public class InboxRealtimeListener {
    private final MessageLookupService messages;
    private final RealtimeSessionRegistry registry;
    private final ObjectMapper json;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onMessageReceived(MessageReceivedEvent event) {
        try {
            messages.find(event.organizationId(), event.messageId()).ifPresent(message -> registry.broadcast(
                    event.organizationId(), json.writeValueAsString(RealtimeEnvelope.messageCreated(event, message))));
        } catch (RuntimeException e) {
            log.warn("Realtime push failed for message {}", event.messageId(), e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onHistoryImported(HistoryImportedEvent event) {
        try {
            registry.broadcast(event.organizationId(), json.writeValueAsString(RealtimeEnvelope.inboxRefresh()));
        } catch (RuntimeException e) {
            log.warn("Realtime refresh push failed", e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onAttachmentMirrored(AttachmentMirroredEvent event) {
        try {
            registry.broadcast(event.organizationId(),
                    json.writeValueAsString(RealtimeEnvelope.conversationChanged(event.conversationId())));
        } catch (RuntimeException e) {
            log.warn("Realtime push failed for conversation {}", event.conversationId(), e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onMessageStatusChanged(MessageStatusChangedEvent event) {
        try {
            registry.broadcast(event.organizationId(), json.writeValueAsString(RealtimeEnvelope.messageStatus(event)));
        } catch (RuntimeException e) {
            log.warn("Realtime push failed for conversation {}", event.conversationId(), e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onConversationUpdated(ConversationUpdatedEvent event) {
        try {
            registry.broadcast(event.organizationId(),
                    json.writeValueAsString(RealtimeEnvelope.conversationUpdated(event.conversationId())));
        } catch (RuntimeException e) {
            log.warn("Realtime push failed for conversation {}", event.conversationId(), e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onAssignmentChanged(AssignmentChangedEvent event) {
        try {
            registry.broadcast(event.organizationId(), json.writeValueAsString(
                    RealtimeEnvelope.conversationAssigned(event.conversationId(), event.assigneeMembershipId())));
        } catch (RuntimeException e) {
            log.warn("Realtime push failed for conversation {}", event.conversationId(), e);
        }
    }
}
