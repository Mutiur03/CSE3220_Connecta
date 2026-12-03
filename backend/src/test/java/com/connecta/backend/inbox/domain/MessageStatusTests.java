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
        void movesForwardAlongPendingSentDeliveredRead() {
            assertTrue(MessageStatus.PENDING.canMoveTo(MessageStatus.SENT));
            assertTrue(MessageStatus.SENT.canMoveTo(MessageStatus.DELIVERED));
            assertTrue(MessageStatus.SENT.canMoveTo(MessageStatus.READ));
            assertTrue(MessageStatus.DELIVERED.canMoveTo(MessageStatus.READ));
        }

        @Test
        void neverMovesBackwardsOrStaysInPlace() {
            assertFalse(MessageStatus.READ.canMoveTo(MessageStatus.DELIVERED));
            assertFalse(MessageStatus.DELIVERED.canMoveTo(MessageStatus.SENT));
            assertFalse(MessageStatus.SENT.canMoveTo(MessageStatus.PENDING));
            assertFalse(MessageStatus.READ.canMoveTo(MessageStatus.READ));
        }

        @Test
        void failedIsTerminalAndOnlyAnUnconfirmedSendCanFail() {
            for (MessageStatus next : MessageStatus.values()) {
                assertFalse(MessageStatus.FAILED.canMoveTo(next));
            }
            assertTrue(MessageStatus.PENDING.canMoveTo(MessageStatus.FAILED));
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
        void aReadMovesSentAndDeliveredButNeverPendingOrFailed() {
            assertEquals(Set.of(MessageStatus.SENT, MessageStatus.DELIVERED),
                    MessageStatus.advanceableByReceiptTo(MessageStatus.READ));
        }
    }
}
