package com.connecta.backend.inbox.service.outbound;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.service.outbound.OutboundFailure.Outcome;
import com.connecta.backend.meta.service.channel.exception.ChannelDeliveryUnknownException;
import com.connecta.backend.meta.service.channel.exception.ChannelNotConnectedException;
import com.connecta.backend.meta.service.channel.exception.ChannelSendFailedException;
import com.connecta.backend.meta.service.channel.exception.ChannelThrottledException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.channel.exception.ChannelUnreachableException;
import com.connecta.backend.meta.service.history.exception.ConversationNotLinkedException;
import com.connecta.backend.meta.service.channel.exception.MessagingWindowClosedException;
import com.connecta.backend.meta.service.oauth.exception.TokenDecryptionException;
import com.connecta.backend.meta.service.channel.exception.UnsupportedAttachmentException;
import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class OutboundFailureTests {
    private static final IOException CAUSE = new IOException("boom");

    @Nested
    class Retryable {
        @Test
        void aThrottleIsRetriedAndKeepsWhatMetaSaysAboutTheWait() {
            OutboundFailure failure = OutboundFailure.of(new ChannelThrottledException(Duration.ofMinutes(3), CAUSE));

            assertEquals(Outcome.RETRY, failure.outcome());
            assertEquals(Optional.of(Duration.ofMinutes(3)), failure.retryAfter());
        }

        @Test
        void aThrottleWithoutAWaitIsStillRetried() {
            OutboundFailure failure = OutboundFailure.of(new ChannelThrottledException(null, CAUSE));

            assertEquals(Outcome.RETRY, failure.outcome());
            assertEquals(Optional.empty(), failure.retryAfter());
        }

        @Test
        void aConnectionThatCouldNotBeOpenedIsRetriedOnItsOwnScheduleBecauseTheRequestNeverLeft() {
            assertEquals(Outcome.RETRY_UNREACHABLE,
                    OutboundFailure.of(new ChannelUnreachableException(CAUSE)).outcome());
        }
    }

    @Nested
    class Final {
        @Test
        void aClosedWindowFailsWithThatReason() {
            OutboundFailure failure = OutboundFailure.of(new MessagingWindowClosedException());

            assertEquals(Outcome.FAIL, failure.outcome());
            assertEquals(MessageFailureReason.WINDOW_CLOSED, failure.reason());
        }

        @Test
        void aRejectedOrUnreadableTokenFailsAsTokenInvalid() {
            assertEquals(MessageFailureReason.TOKEN_INVALID,
                    OutboundFailure.of(new ChannelTokenExpiredException()).reason());
            assertEquals(MessageFailureReason.TOKEN_INVALID,
                    OutboundFailure.of(new TokenDecryptionException(CAUSE)).reason());
        }

        @Test
        void aRejectionByMetaAndAConnectionThatIsGoneFailAsSendFailed() {
            assertEquals(MessageFailureReason.SEND_FAILED,
                    OutboundFailure.of(new ChannelSendFailedException("rejected")).reason());
            assertEquals(MessageFailureReason.SEND_FAILED,
                    OutboundFailure.of(new ChannelNotConnectedException()).reason());
            assertEquals(MessageFailureReason.SEND_FAILED,
                    OutboundFailure.of(new ConversationNotLinkedException()).reason());
            assertEquals(MessageFailureReason.SEND_FAILED,
                    OutboundFailure.of(new UnsupportedAttachmentException()).reason());
            assertEquals(Outcome.FAIL, OutboundFailure.of(new ChannelSendFailedException("rejected")).outcome());
        }
    }

    @Nested
    class Uncertain {
        @Test
        void aTimeoutAfterTheRequestLeftIsUncertain() {
            assertEquals(Outcome.UNCERTAIN, OutboundFailure.of(new ChannelDeliveryUnknownException(CAUSE)).outcome());
        }

        @Test
        void anUnclassifiedErrorIsUncertainNeverRetriedBecauseASecondSendCouldDuplicate() {
            assertEquals(Outcome.UNCERTAIN, OutboundFailure.of(new IllegalStateException("bug")).outcome());
        }
    }
}
