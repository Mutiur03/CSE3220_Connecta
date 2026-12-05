package com.connecta.backend.inbox.service.outbound;

import com.connecta.backend.inbox.domain.MessageFailureReason;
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
import java.time.Duration;
import java.util.Optional;

record OutboundFailure(Outcome outcome, MessageFailureReason reason, Optional<Duration> retryAfter) {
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
