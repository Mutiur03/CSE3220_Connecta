package com.connecta.backend.realtime.service.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.service.conversation.MessageLookupService;
import com.connecta.backend.inbox.service.inbound.MessageReceivedEvent;
import com.connecta.backend.inbox.service.inbound.MessageStatusChangedEvent;
import com.connecta.backend.realtime.service.session.RealtimeSessionRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class InboxRealtimeListenerTests {
    private final UUID orgId = UUID.randomUUID();
    private final UUID conversationId = UUID.randomUUID();
    private final UUID messageId = UUID.randomUUID();
    private final MessageReceivedEvent event = new MessageReceivedEvent(orgId, conversationId, messageId,
            Channel.MESSENGER, MessageDirection.INBOUND, true);
    private final MessageResponse message = new MessageResponse(messageId, MessageDirection.INBOUND,
            MessageStatus.SENT, null, "hello",
            Instant.parse("2026-11-24T10:00:00Z"), UUID.randomUUID(), "Rina", List.of());

    @Mock
    MessageLookupService messages;

    @Mock
    RealtimeSessionRegistry registry;

    private InboxRealtimeListener listener() {
        return new InboxRealtimeListener(messages, registry, JsonMapper.builder().build());
    }

    @Nested
    class OnMessageReceived {
        @Test
        void broadcastsTheEnvelopeToTheEventsOrganization() {
            when(messages.find(orgId, messageId)).thenReturn(Optional.of(message));

            listener().onMessageReceived(event);

            ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
            verify(registry).broadcast(eq(orgId), json.capture());
            assertThat(json.getValue()).contains("\"type\":\"message.created\"",
                    "\"conversationId\":\"" + conversationId + "\"", "\"messageId\":\"" + messageId + "\"",
                    "\"channel\":\"MESSENGER\"", "\"direction\":\"INBOUND\"", "\"newConversation\":true",
                    "\"text\":\"hello\"", "\"senderName\":\"Rina\"", "\"sentAt\":\"2026-11-24T10:00:00Z\"");
        }

        @Test
        void aMissingMessageSendsNothing() {
            when(messages.find(orgId, messageId)).thenReturn(Optional.empty());

            listener().onMessageReceived(event);

            verify(registry, never()).broadcast(any(), any());
        }

        @Test
        void aFailureIsSwallowedSoThePublisherIsNotAffected() {
            when(messages.find(orgId, messageId)).thenThrow(new IllegalStateException("db down"));

            assertThatCode(() -> listener().onMessageReceived(event)).doesNotThrowAnyException();
            verify(registry, never()).broadcast(any(), any());
        }

        @Test
        void aBroadcastFailureIsSwallowedToo() {
            when(messages.find(orgId, messageId)).thenReturn(Optional.of(message));
            doThrow(new IllegalStateException("boom")).when(registry).broadcast(any(), any());

            assertThatCode(() -> listener().onMessageReceived(event)).doesNotThrowAnyException();
        }
    }

    @Nested
    class OnHistoryImported {
        @Test
        void broadcastsOneRefreshToTheOrganization() {
            listener().onHistoryImported(new com.connecta.backend.inbox.service.inbound.HistoryImportedEvent(orgId));

            ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
            verify(registry).broadcast(eq(orgId), json.capture());
            assertThat(json.getValue()).contains("\"type\":\"inbox.refresh\"");
        }

        @Test
        void aBroadcastFailureIsSwallowed() {
            doThrow(new IllegalStateException("boom")).when(registry).broadcast(any(), any());

            assertThatCode(() -> listener().onHistoryImported(
                    new com.connecta.backend.inbox.service.inbound.HistoryImportedEvent(orgId))).doesNotThrowAnyException();
        }
    }

    @Nested
    class OnMessageStatusChanged {
        @Test
        void aMessageMoveCarriesTheMessageAndItsNewStatus() {
            listener().onMessageStatusChanged(
                    MessageStatusChangedEvent.ofMessage(orgId, conversationId, messageId, MessageStatus.SENT, null));

            ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
            verify(registry).broadcast(eq(orgId), json.capture());
            assertThat(json.getValue()).contains("\"type\":\"message.status\"",
                    "\"conversationId\":\"" + conversationId + "\"", "\"messageId\":\"" + messageId + "\"",
                    "\"status\":\"SENT\"", "\"failureReason\":null", "\"upTo\":null");
        }

        @Test
        void aFailureCarriesItsReason() {
            listener().onMessageStatusChanged(MessageStatusChangedEvent.ofMessage(orgId, conversationId, messageId,
                    MessageStatus.FAILED, MessageFailureReason.WINDOW_CLOSED));

            ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
            verify(registry).broadcast(eq(orgId), json.capture());
            assertThat(json.getValue()).contains("\"status\":\"FAILED\"", "\"failureReason\":\"WINDOW_CLOSED\"");
        }

        @Test
        void aReceiptHasNoMessageIdAndCarriesTheTimeItCovers() {
            Instant until = Instant.parse("2026-11-24T10:00:05Z");
            listener().onMessageStatusChanged(
                    MessageStatusChangedEvent.ofReceipt(orgId, conversationId, MessageStatus.READ, until));

            ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
            verify(registry).broadcast(eq(orgId), json.capture());
            assertThat(json.getValue()).contains("\"type\":\"message.status\"", "\"messageId\":null",
                    "\"status\":\"READ\"", "\"upTo\":\"2026-11-24T10:00:05Z\"");
        }

        @Test
        void aBroadcastFailureIsSwallowed() {
            doThrow(new IllegalStateException("boom")).when(registry).broadcast(any(), any());

            assertThatCode(() -> listener().onMessageStatusChanged(MessageStatusChangedEvent.ofMessage(orgId,
                    conversationId, messageId, MessageStatus.SENT, null))).doesNotThrowAnyException();
        }
    }

    @Nested
    class OnAttachmentMirrored {
        @Test
        void tellsOpenThreadsOfTheConversationToReloadWithTheExistingRefreshType() {
            listener().onAttachmentMirrored(
                    new com.connecta.backend.inbox.service.media.AttachmentMirroredEvent(orgId, conversationId));

            ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
            verify(registry).broadcast(eq(orgId), json.capture());
            assertThat(json.getValue()).contains("\"type\":\"participant.updated\"")
                    .contains("\"conversationId\":\"" + conversationId + "\"");
        }

        @Test
        void aBroadcastFailureIsSwallowed() {
            doThrow(new IllegalStateException("boom")).when(registry).broadcast(any(), any());

            assertThatCode(() -> listener().onAttachmentMirrored(
                    new com.connecta.backend.inbox.service.media.AttachmentMirroredEvent(orgId, conversationId)))
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    class OnConversationUpdated {
        @Test
        void tellsTheOrganizationsInboxesWhichConversationChanged() {
            listener().onConversationUpdated(
                    new com.connecta.backend.inbox.service.conversation.ConversationUpdatedEvent(orgId, conversationId));

            ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
            verify(registry).broadcast(eq(orgId), json.capture());
            assertThat(json.getValue()).contains("\"type\":\"conversation.updated\"")
                    .contains("\"conversationId\":\"" + conversationId + "\"");
        }

        @Test
        void aBroadcastFailureIsSwallowed() {
            doThrow(new IllegalStateException("boom")).when(registry).broadcast(any(), any());

            assertThatCode(() -> listener().onConversationUpdated(
                    new com.connecta.backend.inbox.service.conversation.ConversationUpdatedEvent(orgId, conversationId)))
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    class OnAssignmentChanged {
        private final UUID membershipId = UUID.randomUUID();

        @Test
        void broadcastsTheNewAssigneeOnlyToTheEventsOrganization() {
            listener().onAssignmentChanged(
                    new com.connecta.backend.inbox.service.assignment.AssignmentChangedEvent(orgId, conversationId, membershipId));

            ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
            verify(registry).broadcast(eq(orgId), json.capture());
            verifyNoMoreInteractions(registry);
            assertThat(json.getValue()).contains("\"type\":\"conversation.assigned\"",
                    "\"conversationId\":\"" + conversationId + "\"",
                    "\"assigneeMembershipId\":\"" + membershipId + "\"");
        }

        @Test
        void anUnassignmentCarriesANullAssignee() {
            listener().onAssignmentChanged(
                    new com.connecta.backend.inbox.service.assignment.AssignmentChangedEvent(orgId, conversationId, null));

            ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
            verify(registry).broadcast(eq(orgId), json.capture());
            assertThat(json.getValue()).contains("\"assigneeMembershipId\":null");
        }

        @Test
        void aBroadcastFailureIsSwallowed() {
            doThrow(new IllegalStateException("boom")).when(registry).broadcast(any(), any());

            assertThatCode(() -> listener().onAssignmentChanged(
                    new com.connecta.backend.inbox.service.assignment.AssignmentChangedEvent(orgId, conversationId, membershipId)))
                    .doesNotThrowAnyException();
        }
    }
}
