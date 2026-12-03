package com.connecta.backend.inbox.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.service.StatusReceipt;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class MessageStatusServiceTests {

    private static final Instant WATERMARK = TestClock.NOW;
    private static final Instant UNTIL = WATERMARK.plus(MessageStatusService.WATERMARK_TOLERANCE);

    private ConversationRepository conversations;
    private MessageRepository messages;
    private ApplicationEventPublisher publisher;
    private MessageStatusService service;
    private Organization acme;
    private Conversation thread;

    @BeforeEach
    void setUp() {
        conversations = mock(ConversationRepository.class);
        messages = mock(MessageRepository.class);
        publisher = mock(ApplicationEventPublisher.class);
        service = new MessageStatusService(conversations, messages, publisher);
        acme = withId(new Organization("Acme", "acme"));
        thread = withId(new Conversation(acme, Channel.MESSENGER, "psid-1"));
        when(conversations.findByOrganizationIdAndChannelAndExternalThreadId(acme.getId(), Channel.MESSENGER,
                "psid-1")).thenReturn(Optional.of(thread));
    }

    private static <T> T withId(T entity) {
        TestUsers.set(entity, "id", UUID.randomUUID());
        return entity;
    }

    private static StatusReceipt messenger(MessageStatus status) {
        return StatusReceipt.upTo(status, WebhookObject.PAGE, "psid-1", WATERMARK);
    }

    @Nested
    class Watermarks {

        @Test
        void aDeliveryMovesSentRepliesUpToTheWatermarkAndAnnouncesTheConversation() {
            when(messages.advanceOutbound(acme.getId(), thread.getId(), Set.of(MessageStatus.SENT),
                    MessageStatus.DELIVERED, UNTIL)).thenReturn(2);

            service.apply(acme.getId(), messenger(MessageStatus.DELIVERED));

            verify(publisher).publishEvent(
                    MessageStatusChangedEvent.ofReceipt(acme.getId(), thread.getId(), MessageStatus.DELIVERED, UNTIL));
        }

        @Test
        void aReadMovesSentAndDeliveredReplies() {
            when(messages.advanceOutbound(acme.getId(), thread.getId(),
                    Set.of(MessageStatus.SENT, MessageStatus.DELIVERED), MessageStatus.READ, UNTIL)).thenReturn(1);

            service.apply(acme.getId(), messenger(MessageStatus.READ));

            verify(publisher).publishEvent(
                    MessageStatusChangedEvent.ofReceipt(acme.getId(), thread.getId(), MessageStatus.READ, UNTIL));
        }

        @Test
        void aDeliveryAfterAReadOnlyAsksForSentRowsAndAnnouncesNothingWhenNoneChanged() {
            // Out of order: the READ already moved the rows, so no SENT row is left for the late DELIVERED.
            when(messages.advanceOutbound(any(), any(), any(), any(), any())).thenReturn(0);

            service.apply(acme.getId(), messenger(MessageStatus.DELIVERED));

            verify(messages).advanceOutbound(acme.getId(), thread.getId(), Set.of(MessageStatus.SENT),
                    MessageStatus.DELIVERED, UNTIL);
            verify(publisher, never()).publishEvent(any());
        }
    }

    @Nested
    class InstagramSeen {

        @BeforeEach
        void instagramThread() {
            when(conversations.findByOrganizationIdAndChannelAndExternalThreadId(acme.getId(), Channel.INSTAGRAM,
                    "igsid-1")).thenReturn(Optional.of(thread));
        }

        private StatusReceipt seen(String mid) {
            return StatusReceipt.upToMessage(MessageStatus.READ, WebhookObject.INSTAGRAM, "igsid-1", mid);
        }

        @Test
        void aSeenMessageMovesEveryReplyUpToWhenItWasSent() {
            Message seen = Message.outbound(thread, null, "m.7", "Hi", TestClock.NOW.minusSeconds(60));
            when(messages.findByOrganizationIdAndExternalMessageId(acme.getId(), "m.7")).thenReturn(Optional.of(seen));
            when(messages.advanceOutbound(any(), any(), any(), any(), any())).thenReturn(1);

            service.apply(acme.getId(), seen("m.7"));

            verify(messages).advanceOutbound(acme.getId(), thread.getId(),
                    Set.of(MessageStatus.SENT, MessageStatus.DELIVERED), MessageStatus.READ,
                    TestClock.NOW.minusSeconds(60));
        }

        @Test
        void aSeenMessageOfAnotherConversationChangesNothing() {
            Conversation otherThread = withId(new Conversation(acme, Channel.INSTAGRAM, "igsid-2"));
            Message seen = Message.outbound(otherThread, null, "m.7", "Hi", TestClock.NOW);
            when(messages.findByOrganizationIdAndExternalMessageId(acme.getId(), "m.7")).thenReturn(Optional.of(seen));

            service.apply(acme.getId(), seen("m.7"));

            verify(messages, never()).advanceOutbound(any(), any(), any(), any(), any());
        }

        @Test
        void anUnknownSeenMessageChangesNothing() {
            service.apply(acme.getId(), seen("m.unknown"));

            verify(messages, never()).advanceOutbound(any(), any(), any(), any(), any());
        }
    }

    @Nested
    class TenantScope {

        @Test
        void aReceiptForAConversationTheOrganizationDoesNotHaveChangesNothing() {
            UUID otherOrganization = UUID.randomUUID();
            when(conversations.findByOrganizationIdAndChannelAndExternalThreadId(eq(otherOrganization), any(),
                    any())).thenReturn(Optional.empty());

            service.apply(otherOrganization, messenger(MessageStatus.READ));

            verify(messages, never()).advanceOutbound(any(), any(), any(), any(), any());
            verify(publisher, never()).publishEvent(any());
        }
    }
}
