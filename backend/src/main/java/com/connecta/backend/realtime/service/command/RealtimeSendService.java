package com.connecta.backend.realtime.service.command;

import com.connecta.backend.auth.service.session.SessionService;
import com.connecta.backend.inbox.dto.SendMessageRequest;
import com.connecta.backend.inbox.service.outbound.OutgoingAttachmentService;
import com.connecta.backend.inbox.service.outbound.OutgoingMessageService;
import com.connecta.backend.realtime.dto.RealtimeErrorCode;
import com.connecta.backend.realtime.dto.SendReply;
import com.connecta.backend.realtime.service.session.RealtimeGrant;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class RealtimeSendService {
    private static final Pattern CLIENT_ID = Pattern.compile(SendMessageRequest.CLIENT_ID_PATTERN);

    private final OutgoingMessageService outgoing;
    private final SessionService sessions;
    private final OutgoingAttachmentService attachments;
    private final PendingUploads uploads;

    public record Frame(String clientMessageId, String conversationId, String text, String uploadId) {
        public Frame(String clientMessageId, String conversationId, String text) {
            this(clientMessageId, conversationId, text, null);
        }
    }

    public SendReply send(RealtimeGrant grant, Frame frame) {
        String clientId = frame.clientMessageId();
        if (clientId == null || !CLIENT_ID.matcher(clientId).matches()) {
            return SendReply.error(null, RealtimeErrorCode.INVALID, null, "A reply needs a client message id");
        }
        UUID conversationId = parse(frame.conversationId());
        if (conversationId != null && frame.uploadId() != null) {
            return sendFile(grant, clientId, conversationId, frame.uploadId());
        }
        String text = frame.text() == null ? "" : frame.text().strip();
        if (conversationId == null || text.isEmpty() || text.length() > SendMessageRequest.TEXT_MAX_LENGTH) {
            return SendReply.error(clientId, RealtimeErrorCode.INVALID, null, "Write a reply of 1 to "
                    + SendMessageRequest.TEXT_MAX_LENGTH + " characters");
        }
        if (grant.sessionId() != null && !sessions.isLive(grant.sessionId())) {
            return SendReply.error(clientId, RealtimeErrorCode.FORBIDDEN, null, "Session ended, sign in again");
        }
        try {
            return SendReply.ack(clientId, outgoing.send(grant.userId().toString(), grant.organizationId(),
                    conversationId, text, clientId));
        } catch (RuntimeException e) {
            return failure(clientId, e);
        }
    }

    private SendReply sendFile(RealtimeGrant grant, String clientId, UUID conversationId, String uploadId) {
        if (grant.sessionId() != null && !sessions.isLive(grant.sessionId())) {
            return SendReply.error(clientId, RealtimeErrorCode.FORBIDDEN, null, "Session ended, sign in again");
        }
        String subject = grant.userId().toString();
        try {
            return SendReply.ack(clientId, uploads.sendOnce(uploadId, grant.organizationId(), grant.userId(),
                    conversationId, upload -> attachments.send(subject, grant.organizationId(), conversationId,
                            upload)));
        } catch (RuntimeException e) {
            return failure(clientId, e);
        }
    }

    private static SendReply failure(String clientId, RuntimeException e) {
        RealtimeErrorCode code = RealtimeFailures.codeOf(e);
        if (code == RealtimeErrorCode.UNAVAILABLE) {
            log.warn("Socket send failed: {}", e.getClass().getSimpleName());
        }
        String detail = code == RealtimeErrorCode.NOT_FOUND ? "Conversation not found"
                : code == RealtimeErrorCode.UNAVAILABLE ? "The reply could not be saved, try again"
                : code == RealtimeErrorCode.FORBIDDEN ? "Account not available"
                : RealtimeFailures.detailOf(code, e);
        return SendReply.error(clientId, code, RealtimeFailures.retryAfterSeconds(e), detail);
    }

    private static UUID parse(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
