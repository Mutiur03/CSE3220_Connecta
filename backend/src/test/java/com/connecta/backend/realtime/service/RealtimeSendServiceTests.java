package com.connecta.backend.realtime.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.connecta.backend.auth.service.AccountNotAvailableException;
import com.connecta.backend.auth.service.SessionService;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.service.ClientMessageIdReusedException;
import com.connecta.backend.inbox.service.ConversationNotFoundException;
import com.connecta.backend.inbox.service.OutgoingMessageService;
import com.connecta.backend.inbox.service.SendRateLimitedException;
import com.connecta.backend.meta.service.MessagingWindowClosedException;
import com.connecta.backend.org.service.NotAMemberException;
import com.connecta.backend.realtime.dto.SendReply;
import com.connecta.backend.realtime.service.RealtimeSendService.Frame;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RealtimeSendServiceTests {

    private static final String CID = "0b2f5c1e-1111-4222-8333-944455556666";

    @Mock
    OutgoingMessageService outgoing;

    @Mock
    SessionService sessions;

    private final UUID organizationId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final UUID conversationId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();
    private final RealtimeGrant grant = new RealtimeGrant(organizationId, userId, Instant.now(), sessionId);
    private final Frame frame = new Frame(CID, conversationId.toString(), " hello ");
    private final MessageResponse queued = new MessageResponse(UUID.randomUUID(), MessageDirection.OUTBOUND,
            MessageStatus.QUEUED, null, "hello", null, userId, "Agent", List.of());

    private RealtimeSendService service() {
        return new RealtimeSendService(outgoing, sessions);
    }

    @Nested
    class Accepted {

        @Test
        void aValidFrameIsSentAsTheCallerWithTheTrimmedTextAndAnswersWithAnAck() {
            when(sessions.isLive(sessionId)).thenReturn(true);
            when(outgoing.send(userId.toString(), organizationId, conversationId, "hello", CID)).thenReturn(queued);

            SendReply reply = service().send(grant, frame);

            assertEquals(SendReply.ACK, reply.type());
            assertEquals(CID, reply.clientMessageId());
            assertEquals(queued, reply.message());
        }

        @Test
        void aTicketFromBeforeSessionsExistedSkipsTheLivenessCheck() {
            RealtimeGrant old = new RealtimeGrant(organizationId, userId, Instant.now());
            when(outgoing.send(userId.toString(), organizationId, conversationId, "hello", CID)).thenReturn(queued);

            assertEquals(SendReply.ACK, service().send(old, frame).type());

            verifyNoInteractions(sessions);
        }
    }

    @Nested
    class Invalid {

        @Test
        void aMissingOrBadClientIdIsInvalidAndNothingIsSent() {
            SendReply reply = service().send(grant, new Frame("short", conversationId.toString(), "hello"));

            assertEquals("INVALID", reply.code());
            assertFalse(reply.retryable());
            assertNull(reply.clientMessageId());
            verifyNoInteractions(outgoing);
        }

        @Test
        void aBlankTooLongOrMisaddressedFrameIsInvalidAndNothingIsSent() {
            for (Frame bad : List.of(new Frame(CID, conversationId.toString(), "   "),
                    new Frame(CID, conversationId.toString(), null),
                    new Frame(CID, conversationId.toString(), "x".repeat(1001)),
                    new Frame(CID, "not-a-uuid", "hello"), new Frame(CID, null, "hello"))) {
                SendReply reply = service().send(grant, bad);
                assertEquals("INVALID", reply.code());
                assertEquals(CID, reply.clientMessageId());
            }
            verifyNoInteractions(outgoing, sessions);
        }
    }

    @Nested
    class Refused {

        private SendReply failWith(RuntimeException failure) {
            when(sessions.isLive(sessionId)).thenReturn(true);
            doThrow(failure).when(outgoing).send(any(), any(), any(), any(), any());
            return service().send(grant, frame);
        }

        @Test
        void aRevokedSessionCannotSend() {
            when(sessions.isLive(sessionId)).thenReturn(false);

            SendReply reply = service().send(grant, frame);

            assertEquals("FORBIDDEN", reply.code());
            assertFalse(reply.retryable());
            verify(outgoing, never()).send(any(), any(), any(), any(), any());
        }

        @Test
        void overTheLimitIsRetryableWithTheWait() {
            SendReply reply = failWith(new SendRateLimitedException(Duration.ofSeconds(12)));

            assertEquals("RATE_LIMITED", reply.code());
            assertTrue(reply.retryable());
            assertEquals(12L, reply.retryAfterSeconds());
        }

        @Test
        void aNonMemberAndAnUnknownConversationLookTheSame() {
            SendReply notMember = failWith(new NotAMemberException());
            SendReply unknown = failWith(new ConversationNotFoundException());

            assertEquals("NOT_FOUND", notMember.code());
            assertEquals(notMember.code(), unknown.code());
            assertEquals(notMember.detail(), unknown.detail());
        }

        @Test
        void aReusedIdConflicts() {
            assertEquals("CONFLICT", failWith(new ClientMessageIdReusedException()).code());
        }

        @Test
        void aDisabledAccountIsForbidden() {
            assertEquals("FORBIDDEN", failWith(new AccountNotAvailableException()).code());
        }

        @Test
        void aClosedWindowIsRefusedForGood() {
            SendReply reply = failWith(new MessagingWindowClosedException("closed"));

            assertEquals("REFUSED", reply.code());
            assertFalse(reply.retryable());
        }

        @Test
        void anythingElseIsRetryableAndLeaksNoDetail() {
            SendReply reply = failWith(new IllegalStateException("jdbc:postgresql://secret-host/db"));

            assertEquals("UNAVAILABLE", reply.code());
            assertTrue(reply.retryable());
            assertFalse(reply.detail().contains("secret"));
        }
    }
}
