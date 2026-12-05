package com.connecta.backend.realtime.dto;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.service.MessageReceivedEvent;
import com.connecta.backend.inbox.service.MessageStatusChangedEvent;
import java.time.Instant;
import java.util.UUID;

/** What the server pushes over /ws/inbox. {@code type} is {@code message.created} (a new message), {@code message.status} (a status moved) and others. */
public record RealtimeEnvelope(
        String type,
        UUID conversationId,
        UUID messageId,
        Channel channel,
        MessageDirection direction,
        boolean newConversation,
        MessageResponse message,
        UUID assigneeMembershipId,
        MessageStatus status,
        MessageFailureReason failureReason,
        Instant upTo) {

    public static final String MESSAGE_CREATED = "message.created";
    public static final String PARTICIPANT_UPDATED = "participant.updated";
    public static final String INBOX_REFRESH = "inbox.refresh";
    public static final String CONVERSATION_ASSIGNED = "conversation.assigned";
    public static final String MESSAGE_STATUS = "message.status";
    public static final String CONVERSATION_UPDATED = "conversation.updated";

    /** A customer name was stored: only the conversation id is set, and clients refresh that conversation. */
    public static RealtimeEnvelope participantUpdated(UUID conversationId) {
        return new RealtimeEnvelope(PARTICIPANT_UPDATED, conversationId, null, null, null, false, null, null, null, null, null);
    }

    /**
     * Something shown in the conversation changed (an attachment copy is ready). Sent as {@code participant.updated},
     * which clients already treat as "reload this conversation", so no client change is needed.
     */
    public static RealtimeEnvelope conversationChanged(UUID conversationId) {
        return participantUpdated(conversationId);
    }

    /** The assignee changed; {@code assigneeMembershipId} is null when the conversation was unassigned. */
    public static RealtimeEnvelope conversationAssigned(UUID conversationId, UUID assigneeMembershipId) {
        return new RealtimeEnvelope(CONVERSATION_ASSIGNED, conversationId, null, null, null, false, null,
                assigneeMembershipId, null, null, null);
    }

    /** A conversation's status or read state changed: clients update its row and the unread count. */
    public static RealtimeEnvelope conversationUpdated(UUID conversationId) {
        return new RealtimeEnvelope(CONVERSATION_UPDATED, conversationId, null, null, null, false, null, null, null,
                null, null);
    }

    /** Tells open inboxes to reload: many conversations changed at once (a history import). */
    public static RealtimeEnvelope inboxRefresh() {
        return new RealtimeEnvelope(INBOX_REFRESH, null, null, null, null, false, null, null, null, null, null);
    }

    /**
     * A message moved to a new status. One message carries {@code messageId}; a receipt has none and carries
     * {@code upTo}: every outbound message sent up to then moved forward to {@code status}.
     */
    public static RealtimeEnvelope messageStatus(MessageStatusChangedEvent event) {
        return new RealtimeEnvelope(MESSAGE_STATUS, event.conversationId(), event.messageId(), null, null, false,
                null, null, event.status(), event.failureReason(), event.upTo());
    }

    public static RealtimeEnvelope messageCreated(MessageReceivedEvent event, MessageResponse message) {
        return new RealtimeEnvelope(MESSAGE_CREATED, event.conversationId(), event.messageId(), event.channel(),
                event.direction(), event.newConversation(), message, null, null, null, null);
    }
}
