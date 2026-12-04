package com.connecta.backend.realtime.service;

import com.connecta.backend.auth.service.AccountNotAvailableException;
import com.connecta.backend.auth.service.SessionService;
import com.connecta.backend.inbox.dto.SendMessageRequest;
import com.connecta.backend.inbox.service.ClientMessageIdReusedException;
import com.connecta.backend.inbox.service.ConversationNotFoundException;
import com.connecta.backend.inbox.service.OutgoingMessageService;
import com.connecta.backend.inbox.service.SendRateLimitedException;
import com.connecta.backend.meta.service.ChannelNotConnectedException;
import com.connecta.backend.meta.service.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.ConversationNotLinkedException;
import com.connecta.backend.meta.service.MessagingWindowClosedException;
import com.connecta.backend.meta.service.TokenDecryptionException;
import com.connecta.backend.org.service.NotAMemberException;
import com.connecta.backend.realtime.dto.SendErrorCode;
import com.connecta.backend.realtime.dto.SendReply;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Sends a reply for a socket session. It does what the REST endpoint does (the same {@link OutgoingMessageService},
 * so the same membership, rate, window and idempotency rules, checked again for every frame) and turns each outcome
 * into a {@link SendReply} instead of an HTTP status. Role rule: any member of the session's organization.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class RealtimeSendService {

    private static final Pattern CLIENT_ID = Pattern.compile(SendMessageRequest.CLIENT_ID_PATTERN);

    private final OutgoingMessageService outgoing;
    private final SessionService sessions;

    /** One frame's fields as the client sent them; any may be null when the frame was malformed. */
    public record Frame(String clientMessageId, String conversationId, String text) {
    }

    public SendReply send(RealtimeGrant grant, Frame frame) {
        String clientId = frame.clientMessageId();
        if (clientId == null || !CLIENT_ID.matcher(clientId).matches()) {
            return SendReply.error(null, SendErrorCode.INVALID, null, "A reply needs a client message id");
        }
        UUID conversationId = parse(frame.conversationId());
        String text = frame.text() == null ? "" : frame.text().strip();
        if (conversationId == null || text.isEmpty() || text.length() > SendMessageRequest.TEXT_MAX_LENGTH) {
            return SendReply.error(clientId, SendErrorCode.INVALID, null, "Write a reply of 1 to "
                    + SendMessageRequest.TEXT_MAX_LENGTH + " characters");
        }
        if (grant.sessionId() != null && !sessions.isLive(grant.sessionId())) {
            return SendReply.error(clientId, SendErrorCode.FORBIDDEN, null, "Session ended, sign in again");
        }
        try {
            return SendReply.ack(clientId, outgoing.send(grant.userId().toString(), grant.organizationId(),
                    conversationId, text, clientId));
        } catch (RuntimeException e) {
            return failure(clientId, e);
        }
    }

    private static SendReply failure(String clientId, RuntimeException e) {
        if (e instanceof SendRateLimitedException limited) {
            return SendReply.error(clientId, SendErrorCode.RATE_LIMITED,
                    Math.max(1, limited.retryAfter().toSeconds()), e.getMessage());
        }
        if (e instanceof NotAMemberException || e instanceof ConversationNotFoundException) {
            return SendReply.error(clientId, SendErrorCode.NOT_FOUND, null, "Conversation not found");
        }
        if (e instanceof ClientMessageIdReusedException) {
            return SendReply.error(clientId, SendErrorCode.CONFLICT, null, e.getMessage());
        }
        if (e instanceof AccountNotAvailableException) {
            return SendReply.error(clientId, SendErrorCode.FORBIDDEN, null, "Account not available");
        }
        if (e instanceof ChannelNotConnectedException || e instanceof ConversationNotLinkedException
                || e instanceof MessagingWindowClosedException || e instanceof ChannelTokenExpiredException
                || e instanceof TokenDecryptionException) {
            return SendReply.error(clientId, SendErrorCode.REFUSED, null, e.getMessage());
        }
        log.warn("Socket send failed: {}", e.getClass().getSimpleName());
        return SendReply.error(clientId, SendErrorCode.UNAVAILABLE, null, "The reply could not be saved, try again");
    }

    private static UUID parse(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
