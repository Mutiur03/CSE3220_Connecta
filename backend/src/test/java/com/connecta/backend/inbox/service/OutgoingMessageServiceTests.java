package com.connecta.backend.inbox.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import com.connecta.backend.meta.service.ChannelNotConnectedException;
import com.connecta.backend.meta.service.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.MessagingWindowClosedException;
import com.connecta.backend.meta.service.TokenDecryptionException;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.service.NotAMemberException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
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
    private final MessageResponse queued = new MessageResponse(UUID.randomUUID(), MessageDirection.OUTBOUND,
            MessageStatus.QUEUED, null, "hello", null, UUID.randomUUID(), "Agent", List.of());

    @BeforeEach
    void setUp() {
        service = new OutgoingMessageService(conversations, eligibility, channels, recorder);
    }

    private void conversationFound() {
        when(conversations.find(subject, organizationId, conversationId)).thenReturn(thread);
        when(channels.forChannel(Channel.MESSENGER)).thenReturn(client);
    }

    @Nested
    class Send {

        @Test
        void checksTheReplyWindowAndTheChannelThenQueuesTheReplyInThatOrder() {
            conversationFound();
            when(eligibility.requireReplyAllowed(thread)).thenReturn(ReplyEligibility.STANDARD);
            when(recorder.recordQueued(subject, organizationId, conversationId, "hello", List.of()))
                    .thenReturn(queued);

            MessageResponse sent = service.send(subject, organizationId, conversationId, "hello");

            InOrder order = inOrder(conversations, eligibility, client, recorder);
            order.verify(conversations).find(subject, organizationId, conversationId);
            order.verify(eligibility).requireReplyAllowed(thread);
            order.verify(client).requireSendable(thread);
            order.verify(recorder).recordQueued(subject, organizationId, conversationId, "hello", List.of());
            assertEquals(queued, sent);
        }

        @Test
        void neverCallsMetaTheClientIsOnlyAskedWhetherASendCanStart() {
            conversationFound();
            when(recorder.recordQueued(any(), any(), any(), any(), any())).thenReturn(queued);

            service.send(subject, organizationId, conversationId, "hello");

            verify(client, never()).send(any(), any(), any());
        }

        @Test
        void theOrchestratorIsNotTransactionalAndTheSeparateRecorderIs() throws NoSuchMethodException {
            assertNull(OutgoingMessageService.class.getAnnotation(Transactional.class));
            assertNull(OutgoingMessageService.class
                    .getMethod("send", String.class, UUID.class, UUID.class, String.class)
                    .getAnnotation(Transactional.class));
            assertEquals(Transactional.class, OutgoingMessageRecorder.class
                    .getMethod("recordQueued", String.class, UUID.class, UUID.class, String.class, List.class)
                    .getAnnotation(Transactional.class).annotationType());
        }
    }

    @Nested
    class Refusals {

        @Test
        void aNonMemberStoresNothing() {
            when(conversations.find(subject, organizationId, conversationId)).thenThrow(new NotAMemberException());

            assertThrows(NotAMemberException.class, () -> service.send(subject, organizationId, conversationId, "x"));

            verifyNoInteractions(eligibility, channels, recorder);
        }

        @Test
        void aClosedReplyWindowStoresNothingAndAsksNoChannel() {
            when(conversations.find(subject, organizationId, conversationId)).thenReturn(thread);
            when(eligibility.requireReplyAllowed(thread)).thenThrow(new MessagingWindowClosedException("closed"));

            assertThrows(MessagingWindowClosedException.class,
                    () -> service.send(subject, organizationId, conversationId, "x"));

            verifyNoInteractions(channels, recorder);
        }

        @Test
        void aChannelThatIsNotConnectedStoresNothing() {
            conversationFound();
            doThrow(new ChannelNotConnectedException()).when(client).requireSendable(thread);

            assertThrows(ChannelNotConnectedException.class,
                    () -> service.send(subject, organizationId, conversationId, "x"));

            verifyNoInteractions(recorder);
        }

        @Test
        void aTokenMetaRejectedBeforeStoresNothing() {
            conversationFound();
            doThrow(new ChannelTokenExpiredException()).when(client).requireSendable(thread);

            assertThrows(ChannelTokenExpiredException.class,
                    () -> service.send(subject, organizationId, conversationId, "x"));

            verifyNoInteractions(recorder);
        }

        @Test
        void anUnreadableStoredTokenStoresNothing() {
            conversationFound();
            doThrow(new TokenDecryptionException(new IllegalStateException("bad key"))).when(client)
                    .requireSendable(thread);

            assertThrows(TokenDecryptionException.class,
                    () -> service.send(subject, organizationId, conversationId, "x"));

            verifyNoInteractions(recorder);
        }
    }
}
