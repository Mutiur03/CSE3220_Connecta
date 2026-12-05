package com.connecta.backend.realtime.service;

import com.connecta.backend.auth.service.AccountNotAvailableException;
import com.connecta.backend.file.service.PublicBaseUrlMissingException;
import com.connecta.backend.inbox.service.AssigneeNotAvailableException;
import com.connecta.backend.inbox.service.AssignmentUnchangedException;
import com.connecta.backend.inbox.service.AttachmentTooLargeException;
import com.connecta.backend.inbox.service.ClientMessageIdReusedException;
import com.connecta.backend.inbox.service.ConversationNotFoundException;
import com.connecta.backend.inbox.service.EmptyAttachmentException;
import com.connecta.backend.inbox.service.SendRateLimitedException;
import com.connecta.backend.inbox.service.UnsupportedAttachmentTypeException;
import com.connecta.backend.meta.service.ChannelNotConnectedException;
import com.connecta.backend.meta.service.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.ConversationNotLinkedException;
import com.connecta.backend.meta.service.MessagingWindowClosedException;
import com.connecta.backend.meta.service.TokenDecryptionException;
import com.connecta.backend.meta.service.UnsupportedAttachmentException;
import com.connecta.backend.org.service.InsufficientOrganizationRoleException;
import com.connecta.backend.org.service.MemberNotFoundException;
import com.connecta.backend.org.service.NotAMemberException;
import com.connecta.backend.product.service.ProductNotFoundException;
import com.connecta.backend.realtime.dto.RealtimeErrorCode;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.AccessDeniedException;

/**
 * Turns what a service threw into the socket's error code, the way the exception handlers turn it into an HTTP
 * status for REST. Shared by replies and commands, so one exception means the same code everywhere.
 */
final class RealtimeFailures {

    static final String NOT_FOUND_DETAIL = "Not found";
    static final String UNAVAILABLE_DETAIL = "That did not work, try again";

    private static final Map<RealtimeErrorCode, List<Class<? extends RuntimeException>>> CODES = Map.of(
            RealtimeErrorCode.INVALID, List.of(InvalidCommandException.class, UploadNotFoundException.class,
                    EmptyAttachmentException.class, AttachmentTooLargeException.class,
                    UnsupportedAttachmentTypeException.class),
            RealtimeErrorCode.RATE_LIMITED, List.of(SendRateLimitedException.class),
            RealtimeErrorCode.NOT_FOUND, List.of(NotAMemberException.class, ConversationNotFoundException.class,
                    MemberNotFoundException.class, ProductNotFoundException.class),
            RealtimeErrorCode.CONFLICT, List.of(ClientMessageIdReusedException.class),
            RealtimeErrorCode.FORBIDDEN, List.of(AccountNotAvailableException.class,
                    InsufficientOrganizationRoleException.class, AccessDeniedException.class),
            RealtimeErrorCode.REFUSED, List.of(ChannelNotConnectedException.class,
                    ConversationNotLinkedException.class, MessagingWindowClosedException.class,
                    ChannelTokenExpiredException.class, TokenDecryptionException.class,
                    AssignmentUnchangedException.class, AssigneeNotAvailableException.class,
                    UnsupportedAttachmentException.class, PublicBaseUrlMissingException.class));

    private RealtimeFailures() {
    }

    /** The code for a known failure; anything else is UNAVAILABLE (and worth a log line by the caller). */
    static RealtimeErrorCode codeOf(RuntimeException e) {
        return CODES.entrySet().stream()
                .filter(entry -> entry.getValue().stream().anyMatch(type -> type.isInstance(e)))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(RealtimeErrorCode.UNAVAILABLE);
    }

    /** What the client may show: the service's own wording, except where it could leak or is not written for it. */
    static String detailOf(RealtimeErrorCode code, RuntimeException e) {
        return switch (code) {
            case NOT_FOUND -> NOT_FOUND_DETAIL;
            case UNAVAILABLE -> UNAVAILABLE_DETAIL;
            case FORBIDDEN -> "Not allowed";
            default -> e.getMessage();
        };
    }

    /** Seconds until a RATE_LIMITED caller may try again, else null. */
    static Long retryAfterSeconds(RuntimeException e) {
        return e instanceof SendRateLimitedException limited ? Math.max(1, limited.retryAfter().toSeconds()) : null;
    }
}
