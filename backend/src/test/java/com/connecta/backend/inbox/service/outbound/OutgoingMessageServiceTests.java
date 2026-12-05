package com.connecta.backend.inbox.service.outbound;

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
import com.connecta.backend.meta.service.channel.ChannelClient;
import com.connecta.backend.meta.service.channel.ChannelClientFactory;
import com.connecta.backend.meta.service.channel.exception.ChannelNotConnectedException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.channel.exception.MessagingWindowClosedException;
import com.connecta.backend.meta.service.oauth.exception.TokenDecryptionException;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.service.member.exception.NotAMemberException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.dao.DataIntegrityViolationException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Transactional;
import com.connecta.backend.inbox.service.outbound.exception.ClientMessageIdReusedException;
import com.connecta.backend.inbox.service.conversation.ConversationDetailService;
import com.connecta.backend.inbox.service.outbound.exception.SendRateLimitedException;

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

    @Mock
    SendRateLimiter rateLimiter;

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
        service = new OutgoingMessageService(conversations, eligibility, channels, recorder, rateLimiter);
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
            when(recorder.recordQueued(subject, organizationId, conversationId, "hello", List.of(), null))
                    .thenReturn(queued);

            MessageResponse sent = service.send(subject, organizationId, conversationId, "hello");

            InOrder order = inOrder(conversations, eligibility, client, recorder);
            order.verify(conversations).find(subject, organizationId, conversationId);
            order.verify(eligibility).requireReplyAllowed(thread);
            order.verify(client).requireSendable(thread);
            order.verify(recorder).recordQueued(subject, organizationId, conversationId, "hello", List.of(), null);
            assertEquals(queued, sent);
        }

        @Test
        void neverCallsMetaTheClientIsOnlyAskedWhetherASendCanStart() {
            conversationFound();
            when(recorder.recordQueued(any(), any(), any(), any(), any(), any())).thenReturn(queued);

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
                    .getMethod("recordQueued", String.class, UUID.class, UUID.class, String.class, List.class,
                            String.class)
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

    @Nested
    class ClientMessageId {
        private final UUID userId = UUID.fromString(subject);
        private static final String CLIENT_ID = "0b2f5c1e-1111-4222-8333-944455556666";

        @Test
        void aRepeatReturnsTheStoredReplyAndChecksNothingElse() {
            when(conversations.find(subject, organizationId, conversationId)).thenReturn(thread);
            when(recorder.replay(userId, organizationId, conversationId, CLIENT_ID)).thenReturn(Optional.of(queued));

            MessageResponse sent = service.send(subject, organizationId, conversationId, "hello", CLIENT_ID);

            assertEquals(queued, sent);
            verifyNoInteractions(rateLimiter, eligibility, channels);
            verify(recorder, never()).recordQueued(any(), any(), any(), any(), any(), any());
        }

        @Test
        void aFirstSendIsLimitedChecked_thenStoredUnderItsId() {
            conversationFound();
            when(recorder.replay(userId, organizationId, conversationId, CLIENT_ID)).thenReturn(Optional.empty());
            when(recorder.recordQueued(subject, organizationId, conversationId, "hello", List.of(), CLIENT_ID))
                    .thenReturn(queued);

            service.send(subject, organizationId, conversationId, "hello", CLIENT_ID);

            InOrder order = inOrder(recorder, rateLimiter, eligibility, client);
            order.verify(recorder).replay(userId, organizationId, conversationId, CLIENT_ID);
            order.verify(rateLimiter).acquire(userId);
            order.verify(eligibility).requireReplyAllowed(thread);
            order.verify(client).requireSendable(thread);
            order.verify(recorder).recordQueued(subject, organizationId, conversationId, "hello", List.of(),
                    CLIENT_ID);
        }

        @Test
        void aSendOverTheLimitStoresNothingAndIsNotEligibilityChecked() {
            when(conversations.find(subject, organizationId, conversationId)).thenReturn(thread);
            when(recorder.replay(userId, organizationId, conversationId, CLIENT_ID)).thenReturn(Optional.empty());
            doThrow(new SendRateLimitedException(Duration.ofSeconds(7))).when(rateLimiter).acquire(userId);

            assertThrows(SendRateLimitedException.class,
                    () -> service.send(subject, organizationId, conversationId, "hello", CLIENT_ID));

            verifyNoInteractions(eligibility, channels);
            verify(recorder, never()).recordQueued(any(), any(), any(), any(), any(), any());
        }

        @Test
        void aRaceOnTheUniqueIndexAnswersWithTheRowThatWon() {
            conversationFound();
            when(recorder.replay(userId, organizationId, conversationId, CLIENT_ID)).thenReturn(Optional.empty())
                    .thenReturn(Optional.of(queued));
            when(recorder.recordQueued(subject, organizationId, conversationId, "hello", List.of(), CLIENT_ID))
                    .thenThrow(new DataIntegrityViolationException("duplicate"));

            assertEquals(queued, service.send(subject, organizationId, conversationId, "hello", CLIENT_ID));
        }

        @Test
        void aViolationWithNoRowToFindIsRethrown() {
            conversationFound();
            when(recorder.replay(userId, organizationId, conversationId, CLIENT_ID)).thenReturn(Optional.empty());
            when(recorder.recordQueued(subject, organizationId, conversationId, "hello", List.of(), CLIENT_ID))
                    .thenThrow(new DataIntegrityViolationException("other constraint"));

            assertThrows(DataIntegrityViolationException.class,
                    () -> service.send(subject, organizationId, conversationId, "hello", CLIENT_ID));
        }

        @Test
        void anIdUsedByAnotherSenderIsRefused() {
            when(conversations.find(subject, organizationId, conversationId)).thenReturn(thread);
            when(recorder.replay(userId, organizationId, conversationId, CLIENT_ID))
                    .thenThrow(new ClientMessageIdReusedException());

            assertThrows(ClientMessageIdReusedException.class,
                    () -> service.send(subject, organizationId, conversationId, "hello", CLIENT_ID));

            verifyNoInteractions(rateLimiter);
        }

        @Test
        void aSendWithoutAnIdSkipsTheLookup() {
            conversationFound();
            when(recorder.recordQueued(subject, organizationId, conversationId, "hello", List.of(), null))
                    .thenReturn(queued);

            service.send(subject, organizationId, conversationId, "hello");

            verify(recorder, never()).replay(any(), any(), any(), any());
            verify(rateLimiter).acquire(userId);
        }
    }
}
