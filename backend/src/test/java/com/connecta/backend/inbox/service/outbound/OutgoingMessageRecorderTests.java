package com.connecta.backend.inbox.service.outbound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.AttachmentMirrorProperties;
import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageAttachmentRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.inbox.service.conversation.ConversationNotFoundException;
import com.connecta.backend.inbox.service.inbound.MessageReceivedEvent;
import com.connecta.backend.inbox.service.outbound.exception.ClientMessageIdReusedException;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;

@ExtendWith(MockitoExtension.class)
class OutgoingMessageRecorderTests {
    @Mock
    ConversationRepository conversations;

    @Mock
    MessageRepository messages;

    @Mock
    MessageAttachmentRepository attachments;

    @Mock
    ActiveCaller activeCaller;

    @Mock
    ApplicationEventPublisher publisher;

    OutgoingMessageRecorder recorder;

    private final UUID organizationId = UUID.randomUUID();
    private final UUID conversationId = UUID.randomUUID();
    private final Organization organization = new Organization("Acme", "acme");
    private final User agent = TestUsers.user("agent@example.com", Roles.AGENT);
    private final String subject = agent.getId().toString();
    private final Conversation thread = new Conversation(organization, Channel.MESSENGER, "psid-1");

    @BeforeEach
    void setUp() {
        TestUsers.set(organization, "id", organizationId);
        TestUsers.set(thread, "id", conversationId);
        recorder = new OutgoingMessageRecorder(conversations, messages, attachments, activeCaller, publisher,
                TestClock.FIXED, new AttachmentMirrorProperties(null, null, null, null, null, null, null, null));
        lenient().when(activeCaller.load(subject)).thenReturn(agent);
        lenient().when(conversations.findByIdAndOrganizationId(conversationId, organizationId))
                .thenReturn(Optional.of(thread));
        lenient().when(messages.saveAndFlush(any(Message.class))).thenAnswer(call -> {
            Message saved = call.getArgument(0);
            TestUsers.set(saved, "id", UUID.randomUUID());
            return saved;
        });
    }

    @Nested
    class Replay {
        private static final String CLIENT_ID = "0b2f5c1e-1111-4222-8333-944455556666";

        private Message storedBy(User sender, Conversation in) {
            Message message = Message.queuedOutbound(in, sender, "hello", TestClock.NOW, CLIENT_ID);
            TestUsers.set(message, "id", UUID.randomUUID());
            return message;
        }

        @Test
        void aRepeatOfTheSendersOwnReplyReturnsTheStoredOne() {
            Message existing = storedBy(agent, thread);
            when(messages.findByOrganizationIdAndClientMessageId(organizationId, CLIENT_ID))
                    .thenReturn(Optional.of(existing));

            Optional<MessageResponse> replay = recorder.replay(agent.getId(), organizationId, conversationId, CLIENT_ID);

            assertEquals(existing.getId(), replay.orElseThrow().id());
            verify(messages, never()).saveAndFlush(any());
        }

        @Test
        void anUnknownIdIsNotAReplay() {
            when(messages.findByOrganizationIdAndClientMessageId(organizationId, CLIENT_ID))
                    .thenReturn(Optional.empty());

            assertTrue(recorder.replay(agent.getId(), organizationId, conversationId, CLIENT_ID).isEmpty());
        }

        @Test
        void anIdOfAnotherSenderIsRefused() {
            when(messages.findByOrganizationIdAndClientMessageId(organizationId, CLIENT_ID))
                    .thenReturn(Optional.of(storedBy(TestUsers.user("other@example.com", Roles.AGENT), thread)));

            assertThrows(ClientMessageIdReusedException.class,
                    () -> recorder.replay(agent.getId(), organizationId, conversationId, CLIENT_ID));
        }

        @Test
        void anIdOfAnotherConversationIsRefused() {
            Conversation elsewhere = new Conversation(organization, Channel.MESSENGER, "psid-2");
            TestUsers.set(elsewhere, "id", UUID.randomUUID());
            when(messages.findByOrganizationIdAndClientMessageId(organizationId, CLIENT_ID))
                    .thenReturn(Optional.of(storedBy(agent, elsewhere)));

            assertThrows(ClientMessageIdReusedException.class,
                    () -> recorder.replay(agent.getId(), organizationId, conversationId, CLIENT_ID));
        }

        @Test
        void aReplyIsStoredUnderItsClientId() {
            recorder.recordQueued(subject, organizationId, conversationId, "hello", List.of(), CLIENT_ID);

            ArgumentCaptor<Message> saved = ArgumentCaptor.forClass(Message.class);
            verify(messages).saveAndFlush(saved.capture());
            assertEquals(CLIENT_ID, saved.getValue().getClientMessageId());
        }
    }

    @Nested
    class RecordQueued {
        @Test
        void storesTheReplyAsQueuedAndDueAtOnceWithoutAMetaId() {
            MessageResponse response = recorder.recordQueued(subject, organizationId, conversationId, "hello",
                    List.of());

            ArgumentCaptor<Message> saved = ArgumentCaptor.forClass(Message.class);
            verify(messages).saveAndFlush(saved.capture());
            Message message = saved.getValue();
            assertEquals(MessageStatus.QUEUED, message.getStatus());
            assertEquals(MessageDirection.OUTBOUND, message.getDirection());
            assertEquals("hello", message.getBody());
            assertEquals(agent, message.getSentByUser());
            assertNull(message.getExternalMessageId());
            assertEquals(TestClock.NOW, message.getNextAttemptAt());
            assertEquals(0, message.getAttempts());
            assertEquals(MessageStatus.QUEUED, response.status());
            assertTrue(response.attachments().isEmpty());
        }

        @Test
        void movesTheLastMessageTimeAndMarksTheThreadRead() {
            thread.markUnread();

            recorder.recordQueued(subject, organizationId, conversationId, "hello", List.of());

            assertEquals(TestClock.NOW, thread.getLastMessageAt());
            assertFalse(thread.isUnread());
        }

        @Test
        void announcesTheMessageForLiveUpdatesAndTheQueueEntryForThePublisherInsideTheTransaction() {
            recorder.recordQueued(subject, organizationId, conversationId, "hello", List.of());

            ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
            verify(publisher, times(2)).publishEvent(events.capture());
            MessageReceivedEvent received = (MessageReceivedEvent) events.getAllValues().get(0);
            OutboundMessageQueued queued = (OutboundMessageQueued) events.getAllValues().get(1);
            assertEquals(MessageDirection.OUTBOUND, received.direction());
            assertEquals(received.messageId(), queued.messageId());
            assertEquals(conversationId, queued.conversationId());
        }

        @Test
        @SuppressWarnings("unchecked")
        void storesTheAttachmentRowWithTheStoredFile() {
            UUID fileId = UUID.randomUUID();
            when(attachments.saveAll(anyList())).thenAnswer(call -> call.getArgument(0));

            MessageResponse response = recorder.recordQueued(subject, organizationId, conversationId, "[Photo]",
                    List.of(new OutgoingAttachment(AttachmentKind.IMAGE, "https://x/f", "cat.png", "image/png",
                            fileId)));

            ArgumentCaptor<List<MessageAttachment>> saved = ArgumentCaptor.forClass(List.class);
            verify(attachments).saveAll(saved.capture());
            assertEquals(fileId, saved.getValue().get(0).getStoredFileId());
            assertEquals(1, response.attachments().size());
        }

        @Test
        void aMissingConversationIsNotFoundAndNothingIsStoredOrPublished() {
            when(conversations.findByIdAndOrganizationId(conversationId, organizationId))
                    .thenReturn(Optional.empty());

            assertThrows(ConversationNotFoundException.class,
                    () -> recorder.recordQueued(subject, organizationId, conversationId, "hello", List.of()));

            verify(messages, never()).saveAndFlush(any());
            verify(publisher, never()).publishEvent(any(Object.class));
        }

        @Test
        void itIsOneTransaction() throws NoSuchMethodException {
            assertEquals(Transactional.class, OutgoingMessageRecorder.class.getMethod("recordQueued", String.class,
                    UUID.class, UUID.class, String.class, List.class).getAnnotation(Transactional.class)
                    .annotationType());
        }
    }
}
