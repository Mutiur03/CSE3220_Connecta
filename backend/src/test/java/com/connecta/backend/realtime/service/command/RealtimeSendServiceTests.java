package com.connecta.backend.realtime.service.command;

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

import com.connecta.backend.auth.service.exception.AccountNotAvailableException;
import com.connecta.backend.auth.service.session.SessionService;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.service.outbound.exception.ClientMessageIdReusedException;
import com.connecta.backend.inbox.service.conversation.ConversationNotFoundException;
import com.connecta.backend.inbox.service.outbound.AttachmentUpload;
import com.connecta.backend.inbox.service.outbound.OutgoingAttachmentService;
import com.connecta.backend.inbox.service.outbound.OutgoingMessageService;
import com.connecta.backend.inbox.service.outbound.exception.SendRateLimitedException;
import com.connecta.backend.meta.service.channel.exception.MessagingWindowClosedException;
import com.connecta.backend.org.service.member.exception.NotAMemberException;
import com.connecta.backend.realtime.dto.SendReply;
import com.connecta.backend.realtime.service.command.RealtimeSendService.Frame;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.connecta.backend.realtime.service.session.RealtimeGrant;

@ExtendWith(MockitoExtension.class)
class RealtimeSendServiceTests {
    private static final String CID = "0b2f5c1e-1111-4222-8333-944455556666";

    @Mock
    OutgoingMessageService outgoing;

    @Mock
    SessionService sessions;

    @Mock
    OutgoingAttachmentService attachments;

    private final UUID organizationId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final UUID conversationId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();
    private final RealtimeGrant grant = new RealtimeGrant(organizationId, userId, Instant.now(), sessionId);
    private final Frame frame = new Frame(CID, conversationId.toString(), " hello ");
    private final MessageResponse queued = new MessageResponse(UUID.randomUUID(), MessageDirection.OUTBOUND,
            MessageStatus.QUEUED, null, "hello", null, userId, "Agent", List.of());

    private RealtimeSendService service() {
        return new RealtimeSendService(outgoing, sessions, attachments, uploads);
    }

    private final PendingUploads uploads = new PendingUploads(java.time.Clock.systemUTC());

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
    class Files {
        private final AttachmentUpload file = new AttachmentUpload(new byte[] {1}, "image/png", "a.png");

        private Frame fileFrame(String uploadId) {
            return new Frame(CID, conversationId.toString(), null, uploadId);
        }

        @Test
        void sendsTheSlotsFileOnceAndAnswersARepeatWithTheSameAck() {
            String slot = uploads.reserve(organizationId, userId, conversationId);
            uploads.fill(slot, file);
            when(sessions.isLive(sessionId)).thenReturn(true);
            when(attachments.send(userId.toString(), organizationId, conversationId, file)).thenReturn(queued);

            SendReply first = service().send(grant, fileFrame(slot));
            SendReply again = service().send(grant, fileFrame(slot));

            assertEquals(SendReply.ACK, first.type());
            assertEquals(queued, first.message());
            assertEquals(queued, again.message());
            verify(attachments, org.mockito.Mockito.times(1)).send(any(), any(), any(), any());
        }

        @Test
        void anUnknownSlotIsInvalidAndSendsNothing() {
            when(sessions.isLive(sessionId)).thenReturn(true);

            SendReply reply = service().send(grant, fileFrame("unknown"));

            assertEquals("INVALID", reply.code());
            verifyNoInteractions(attachments);
        }

        @Test
        void aRevokedSessionCannotSendAFile() {
            when(sessions.isLive(sessionId)).thenReturn(false);

            assertEquals("FORBIDDEN", service().send(grant, fileFrame("any")).code());
            verifyNoInteractions(attachments);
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
