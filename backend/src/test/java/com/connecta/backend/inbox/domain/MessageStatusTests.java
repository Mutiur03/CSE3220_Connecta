package com.connecta.backend.inbox.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class MessageStatusTests {

    @Nested
    class CanMoveTo {

        @Test
        void movesForwardAlongQueuedSendingSentDeliveredRead() {
            assertTrue(MessageStatus.QUEUED.canMoveTo(MessageStatus.SENDING));
            assertTrue(MessageStatus.SENDING.canMoveTo(MessageStatus.SENT));
            assertTrue(MessageStatus.SENT.canMoveTo(MessageStatus.DELIVERED));
            assertTrue(MessageStatus.SENT.canMoveTo(MessageStatus.READ));
            assertTrue(MessageStatus.DELIVERED.canMoveTo(MessageStatus.READ));
        }

        @Test
        void neverMovesBackwardsOrStaysInPlace() {
            assertFalse(MessageStatus.READ.canMoveTo(MessageStatus.DELIVERED));
            assertFalse(MessageStatus.DELIVERED.canMoveTo(MessageStatus.SENT));
            assertFalse(MessageStatus.SENT.canMoveTo(MessageStatus.SENDING));
            assertFalse(MessageStatus.SENT.canMoveTo(MessageStatus.QUEUED));
            assertFalse(MessageStatus.READ.canMoveTo(MessageStatus.READ));
        }

        @Test
        void aSendingReplyMayGoBackToQueuedOnlyForARetry() {
            assertTrue(MessageStatus.SENDING.canMoveTo(MessageStatus.QUEUED));
            assertFalse(MessageStatus.UNCERTAIN.canMoveTo(MessageStatus.QUEUED));
            assertFalse(MessageStatus.UNCERTAIN.canMoveTo(MessageStatus.SENDING));
        }

        @Test
        void anUncertainReplyOnlyBecomesSentWhenMetasEchoConfirmsIt() {
            assertTrue(MessageStatus.UNCERTAIN.canMoveTo(MessageStatus.SENT));
            assertFalse(MessageStatus.UNCERTAIN.canMoveTo(MessageStatus.FAILED));
            assertFalse(MessageStatus.UNCERTAIN.canMoveTo(MessageStatus.DELIVERED));
            assertTrue(MessageStatus.SENDING.canMoveTo(MessageStatus.UNCERTAIN));
            assertFalse(MessageStatus.QUEUED.canMoveTo(MessageStatus.UNCERTAIN));
        }

        @Test
        void failedIsTerminalAndOnlyAReplyThatWasNotAcceptedCanFail() {
            for (MessageStatus next : MessageStatus.values()) {
                assertFalse(MessageStatus.FAILED.canMoveTo(next));
            }
            assertTrue(MessageStatus.SENDING.canMoveTo(MessageStatus.FAILED));
            assertTrue(MessageStatus.QUEUED.canMoveTo(MessageStatus.FAILED));
            assertFalse(MessageStatus.SENT.canMoveTo(MessageStatus.FAILED));
            assertFalse(MessageStatus.READ.canMoveTo(MessageStatus.FAILED));
        }
    }

    @Nested
    class AdvanceableByReceipt {

        @Test
        void aDeliveryMovesOnlySentMessages() {
            assertEquals(Set.of(MessageStatus.SENT), MessageStatus.advanceableByReceiptTo(MessageStatus.DELIVERED));
        }

        @Test
        void aReadMovesSentAndDeliveredButNeverAnUnsentOrFailedReply() {
            assertEquals(Set.of(MessageStatus.SENT, MessageStatus.DELIVERED),
                    MessageStatus.advanceableByReceiptTo(MessageStatus.READ));
        }
    }
}
