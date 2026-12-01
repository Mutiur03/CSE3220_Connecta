package com.connecta.backend.inbox.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.meta.service.ChannelClient;
import com.connecta.backend.meta.service.ChannelClientFactory;
import com.connecta.backend.meta.service.ChannelDeliveryUnknownException;
import com.connecta.backend.meta.service.ChannelNotConnectedException;
import com.connecta.backend.meta.service.ChannelSendFailedException;
import com.connecta.backend.meta.service.MessagingWindowClosedException;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.service.NotAMemberException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

@ExtendWith(MockitoExtension.class)
class OutgoingMessageServiceTests {

    @Mock
    ConversationDetailService conversations;

    @Mock
    MessagingEligibilityService eligibility;

    @Mock
    ChannelClientFactory channels;

    @Mock
    ChannelClient client;

    @Mock
    OutgoingMessageRecorder recorder;

    OutgoingMessageService service;

    private final UUID organizationId = UUID.randomUUID();
    private final UUID conversationId = UUID.randomUUID();
    private final Organization organization = new Organization("Acme", "acme");
    private final String subject = UUID.randomUUID().toString();
    private final Conversation thread = new Conversation(organization, Channel.MESSENGER, "psid-1");
    private final MessageResponse stored = new MessageResponse(UUID.randomUUID(), MessageDirection.OUTBOUND,
            MessageStatus.SENT, null, "hello", null, UUID.randomUUID(), "Agent", List.of());

    @BeforeEach
    void setUp() {
        service = new OutgoingMessageService(conversations, eligibility, channels, recorder);
    }

    private void conversationFound() {
        when(conversations.find(subject, organizationId, conversationId)).thenReturn(thread);
        when(eligibility.requireReplyAllowed(thread)).thenReturn(ReplyEligibility.STANDARD);
        when(channels.forChannel(Channel.MESSENGER)).thenReturn(client);
    }

    @Nested
    class Send {

        @Test
        void loadsTheConversationSendsThroughMetaThenRecordsInThatOrder() {
            conversationFound();
            when(client.send(thread, "hello", ReplyEligibility.STANDARD)).thenReturn("mid.1");
            when(recorder.record(subject, organizationId, conversationId, "mid.1", "hello")).thenReturn(stored);

            MessageResponse sent = service.send(subject, organizationId, conversationId, "hello");

            InOrder order = inOrder(conversations, eligibility, client, recorder);
            order.verify(conversations).find(subject, organizationId, conversationId);
            order.verify(eligibility).requireReplyAllowed(thread);
            order.verify(client).send(thread, "hello", ReplyEligibility.STANDARD);
            order.verify(recorder).record(subject, organizationId, conversationId, "mid.1", "hello");
            assertEquals(stored, sent);
        }

        @Test
        void theOrchestratorIsNotTransactionalAndTheSeparateRecorderIs() throws NoSuchMethodException {
            assertNull(OutgoingMessageService.class.getAnnotation(Transactional.class));
            assertNull(OutgoingMessageService.class
                    .getMethod("send", String.class, UUID.class, UUID.class, String.class)
                    .getAnnotation(Transactional.class));
            assertEquals(Transactional.class, OutgoingMessageRecorder.class
                    .getMethod("record", String.class, UUID.class, UUID.class, String.class, String.class)
                    .getAnnotation(Transactional.class).annotationType());
        }
    }

    @Nested
    class DuplicateFromEcho {

        @Test
        void aConstraintViolationFallsBackToTheStoredRowInANewTransaction() {
            conversationFound();
            when(client.send(any(), any(), any())).thenReturn("mid.1");
            when(recorder.record(subject, organizationId, conversationId, "mid.1", "hello"))
                    .thenThrow(new DataIntegrityViolationException("uq_messages_external"));
            when(recorder.attributeStored(subject, organizationId, "mid.1")).thenReturn(Optional.of(stored));

            assertEquals(stored, service.send(subject, organizationId, conversationId, "hello"));
        }

        @Test
        void aViolationWithNoStoredRowIsRethrown() {
            conversationFound();
            when(client.send(any(), any(), any())).thenReturn("mid.1");
            DataIntegrityViolationException other = new DataIntegrityViolationException("not null");
            when(recorder.record(any(), any(), any(), any(), any())).thenThrow(other);
            when(recorder.attributeStored(subject, organizationId, "mid.1")).thenReturn(Optional.empty());

            DataIntegrityViolationException thrown = assertThrows(DataIntegrityViolationException.class,
                    () -> service.send(subject, organizationId, conversationId, "hello"));

            assertSame(other, thrown);
        }
    }

    @Nested
    class Failures {

        @Test
        void aNonMemberSendsNothing() {
            when(conversations.find(subject, organizationId, conversationId)).thenThrow(new NotAMemberException());

            assertThrows(NotAMemberException.class,
                    () -> service.send(subject, organizationId, conversationId, "hi"));

            verify(channels, never()).forChannel(any());
            verify(recorder, never()).record(any(), any(), any(), any(), any());
        }

        @Test
        void anotherTenantsConversationIsNotFound() {
            when(conversations.find(subject, organizationId, conversationId))
                    .thenThrow(new ConversationNotFoundException());

            assertThrows(ConversationNotFoundException.class,
                    () -> service.send(subject, organizationId, conversationId, "hi"));

            verify(recorder, never()).record(any(), any(), any(), any(), any());
        }

        @Test
        void aChannelWithoutAConnectedAccountStoresNothing() {
            conversationFound();
            when(client.send(any(), any(), any())).thenThrow(new ChannelNotConnectedException());

            assertThrows(ChannelNotConnectedException.class,
                    () -> service.send(subject, organizationId, conversationId, "hi"));

            verify(recorder, never()).record(any(), any(), any(), any(), any());
        }

        @Test
        void aMetaFailureIsRecordedAsRefusedAndTheSameExceptionIsThrown() {
            conversationFound();
            ChannelSendFailedException failure = new ChannelSendFailedException("boom");
            when(client.send(any(), any(), any())).thenThrow(failure);

            assertSame(failure, assertThrows(ChannelSendFailedException.class,
                    () -> service.send(subject, organizationId, conversationId, "hi")));

            verify(recorder).recordRefused(subject, organizationId, conversationId, "hi", failure);
            verify(recorder, never()).record(any(), any(), any(), any(), any());
            verify(recorder, never()).attributeStored(any(), any(), any());
        }

        @Test
        void aClosedReplyWindowFromMetaIsRecordedAsRefused() {
            conversationFound();
            MessagingWindowClosedException refused = new MessagingWindowClosedException();
            when(client.send(any(), any(), any())).thenThrow(refused);

            assertThrows(MessagingWindowClosedException.class,
                    () -> service.send(subject, organizationId, conversationId, "hi"));

            verify(recorder).recordRefused(subject, organizationId, conversationId, "hi", refused);
            verify(recorder, never()).record(any(), any(), any(), any(), any());
        }

        @Test
        void anUnknownOutcomeIsRecordedAsPendingAndTheSameExceptionIsThrown() {
            conversationFound();
            ChannelDeliveryUnknownException unknown = new ChannelDeliveryUnknownException(new RuntimeException());
            when(client.send(any(), any(), any())).thenThrow(unknown);

            assertSame(unknown, assertThrows(ChannelDeliveryUnknownException.class,
                    () -> service.send(subject, organizationId, conversationId, "hi")));

            verify(recorder).recordPending(subject, organizationId, conversationId, "hi", List.of());
            verify(recorder, never()).recordRefused(any(), any(), any(), any(), any());
        }

        @Test
        void aFailedRecordNeverReplacesTheSendFailure() {
            conversationFound();
            ChannelSendFailedException failure = new ChannelSendFailedException("boom");
            when(client.send(any(), any(), any())).thenThrow(failure);
            IllegalStateException databaseDown = new IllegalStateException("db");
            doThrow(databaseDown).when(recorder).recordRefused(any(), any(), any(), any(), any());

            ChannelSendFailedException thrown = assertThrows(ChannelSendFailedException.class,
                    () -> service.send(subject, organizationId, conversationId, "hi"));

            assertSame(failure, thrown);
            assertSame(databaseDown, thrown.getSuppressed()[0]);
        }
    }

    @Nested
    class Eligibility {

        @Test
        void aHumanAgentDecisionIsPassedToTheChannel() {
            when(conversations.find(subject, organizationId, conversationId)).thenReturn(thread);
            when(eligibility.requireReplyAllowed(thread)).thenReturn(ReplyEligibility.HUMAN_AGENT);
            when(channels.forChannel(Channel.MESSENGER)).thenReturn(client);
            when(client.send(thread, "hello", ReplyEligibility.HUMAN_AGENT)).thenReturn("mid.1");
            when(recorder.record(subject, organizationId, conversationId, "mid.1", "hello")).thenReturn(stored);

            assertEquals(stored, service.send(subject, organizationId, conversationId, "hello"));
        }

        @Test
        void aRefusedReplyCallsNoChannelAndStoresNothing() {
            when(conversations.find(subject, organizationId, conversationId)).thenReturn(thread);
            when(eligibility.requireReplyAllowed(thread)).thenThrow(new MessagingWindowClosedException("closed"));

            assertThrows(MessagingWindowClosedException.class,
                    () -> service.send(subject, organizationId, conversationId, "hello"));

            verifyNoInteractions(channels, client, recorder);
        }
    }
}
