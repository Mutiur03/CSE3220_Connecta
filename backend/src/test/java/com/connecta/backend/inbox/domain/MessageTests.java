package com.connecta.backend.inbox.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.connecta.backend.org.domain.Organization;
import java.time.Instant;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class MessageTests {

    private static final Instant SENT_AT = Instant.parse("2026-12-01T10:00:00Z");

    private final Conversation conversation = new Conversation(new Organization("Acme", "acme"), Channel.MESSENGER,
            "psid-1");

    @Nested
    class Creation {

        @Test
        void anAcceptedReplyAndAnInboundMessageAreSent() {
            assertEquals(MessageStatus.SENT,
                    Message.outbound(conversation, null, "mid.1", "hi", SENT_AT).getStatus());
            assertEquals(MessageStatus.SENT,
                    Message.inbound(conversation, null, "mid.2", "hi", SENT_AT).getStatus());
        }

        @Test
        void aRefusedSendIsFailedWithItsReasonAndNoMetaId() {
            Message failed = Message.failedOutbound(conversation, null, "hi", SENT_AT,
                    MessageFailureReason.WINDOW_CLOSED);

            assertEquals(MessageStatus.FAILED, failed.getStatus());
            assertEquals(MessageFailureReason.WINDOW_CLOSED, failed.getFailureReason());
            assertNull(failed.getExternalMessageId());
        }
    }

    @Nested
    class AdvanceTo {

        @Test
        void movesForwardOnly() {
            Message message = Message.outbound(conversation, null, "mid.1", "hi", SENT_AT);

            assertTrue(message.advanceTo(MessageStatus.READ));
            assertFalse(message.advanceTo(MessageStatus.DELIVERED));
            assertEquals(MessageStatus.READ, message.getStatus());
        }

        @Test
        void aFailedMessageNeverMoves() {
            Message failed = Message.failedOutbound(conversation, null, "hi", SENT_AT,
                    MessageFailureReason.SEND_FAILED);

            assertFalse(failed.advanceTo(MessageStatus.SENT));
            assertEquals(MessageStatus.FAILED, failed.getStatus());
        }

        @Test
        void anInboundMessageNeverMoves() {
            Message inbound = Message.inbound(conversation, null, "mid.2", "hi", SENT_AT);

            assertFalse(inbound.advanceTo(MessageStatus.READ));
            assertEquals(MessageStatus.SENT, inbound.getStatus());
        }
    }

    @Nested
    class ConfirmSent {

        @Test
        void anUncertainSendGetsMetasIdAndBecomesSent() {
            Message uncertain = inStatus(MessageStatus.UNCERTAIN);

            assertTrue(uncertain.confirmSent("mid.1"));

            assertEquals(MessageStatus.SENT, uncertain.getStatus());
            assertEquals("mid.1", uncertain.getExternalMessageId());
        }

        @Test
        void aSendingMessageIsConfirmedByTheEchoToo() {
            Message sending = inStatus(MessageStatus.SENDING);

            assertTrue(sending.confirmSent("mid.1"));

            assertEquals(MessageStatus.SENT, sending.getStatus());
        }

        @Test
        void aQueuedMessageHasNotBeenSentSoAnEchoCannotConfirmIt() {
            Message queued = Message.queuedOutbound(conversation, null, "hi", SENT_AT);

            assertFalse(queued.confirmSent("mid.1"));

            assertEquals(MessageStatus.QUEUED, queued.getStatus());
            assertNull(queued.getExternalMessageId());
        }

        private Message inStatus(MessageStatus status) {
            Message message = Message.queuedOutbound(conversation, null, "hi", SENT_AT);
            ReflectionTestUtils.setField(message, "status", status);
            return message;
        }

        @Test
        void aMessageThatIsNotWaitingIsLeftAlone() {
            Message sent = Message.outbound(conversation, null, "mid.1", "hi", SENT_AT);

            assertFalse(sent.confirmSent("mid.other"));

            assertEquals("mid.1", sent.getExternalMessageId());
        }
    }
}
