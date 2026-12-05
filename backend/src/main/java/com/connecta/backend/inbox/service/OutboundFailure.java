package com.connecta.backend.inbox.service;

import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.meta.service.ChannelDeliveryUnknownException;
import com.connecta.backend.meta.service.ChannelNotConnectedException;
import com.connecta.backend.meta.service.ChannelSendFailedException;
import com.connecta.backend.meta.service.ChannelThrottledException;
import com.connecta.backend.meta.service.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.ChannelUnreachableException;
import com.connecta.backend.meta.service.ConversationNotLinkedException;
import com.connecta.backend.meta.service.MessagingWindowClosedException;
import com.connecta.backend.meta.service.TokenDecryptionException;
import com.connecta.backend.meta.service.UnsupportedAttachmentException;
import java.time.Duration;
import java.util.Optional;

/**
 * What a failed send means for the queue. Only a failure that is certain not to have reached Meta is retried
 * ({@link Outcome#RETRY}: throttled, or the connection could not be opened) and only up to the attempt limit. A
 * refusal that is certain is final ({@link Outcome#FAIL} with its reason). Anything else, a timeout after the
 * request left or an error nobody classified, is {@link Outcome#UNCERTAIN}: Meta's Send API has no idempotency key,
 * so a second request could deliver the reply twice, and the queue never sends it again.
 *
 * @param retryAfter how long Meta says the throttle lasts, for a RETRY
 * @param reason the failure reason, for a FAIL
 */
record OutboundFailure(Outcome outcome, MessageFailureReason reason, Optional<Duration> retryAfter) {

    /** RETRY is a throttle; RETRY_UNREACHABLE is a failed connection, which has its own, shorter schedule. */
    enum Outcome { RETRY, RETRY_UNREACHABLE, FAIL, UNCERTAIN }

    static OutboundFailure of(RuntimeException failure) {
        if (failure instanceof ChannelDeliveryUnknownException) {
            return new OutboundFailure(Outcome.UNCERTAIN, null, Optional.empty());
        }
        if (failure instanceof ChannelThrottledException throttled) {
            return new OutboundFailure(Outcome.RETRY, null, throttled.retryAfter());
        }
        if (failure instanceof ChannelUnreachableException) {
            return new OutboundFailure(Outcome.RETRY_UNREACHABLE, null, Optional.empty());
        }
        if (failure instanceof MessagingWindowClosedException) {
            return refused(MessageFailureReason.WINDOW_CLOSED);
        }
        if (failure instanceof ChannelTokenExpiredException || failure instanceof TokenDecryptionException) {
            return refused(MessageFailureReason.TOKEN_INVALID);
        }
        if (failure instanceof ChannelSendFailedException || failure instanceof ChannelNotConnectedException
                || failure instanceof ConversationNotLinkedException
                || failure instanceof UnsupportedAttachmentException) {
            return refused(MessageFailureReason.SEND_FAILED);
        }
        return new OutboundFailure(Outcome.UNCERTAIN, null, Optional.empty());
    }

    private static OutboundFailure refused(MessageFailureReason reason) {
        return new OutboundFailure(Outcome.FAIL, reason, Optional.empty());
    }
}
