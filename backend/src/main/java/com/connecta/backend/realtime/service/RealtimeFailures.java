package com.connecta.backend.realtime.service;

import com.connecta.backend.auth.service.AccountNotAvailableException;
import com.connecta.backend.file.service.PublicBaseUrlMissingException;
import com.connecta.backend.inbox.service.assignment.exception.AssigneeNotAvailableException;
import com.connecta.backend.inbox.service.assignment.exception.AssignmentUnchangedException;
import com.connecta.backend.inbox.service.outbound.exception.AttachmentTooLargeException;
import com.connecta.backend.inbox.service.outbound.exception.ClientMessageIdReusedException;
import com.connecta.backend.inbox.service.conversation.ConversationNotFoundException;
import com.connecta.backend.inbox.service.outbound.exception.EmptyAttachmentException;
import com.connecta.backend.inbox.service.outbound.exception.SendRateLimitedException;
import com.connecta.backend.inbox.service.outbound.exception.UnsupportedAttachmentTypeException;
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

    static RealtimeErrorCode codeOf(RuntimeException e) {
        return CODES.entrySet().stream()
                .filter(entry -> entry.getValue().stream().anyMatch(type -> type.isInstance(e)))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(RealtimeErrorCode.UNAVAILABLE);
    }

    static String detailOf(RealtimeErrorCode code, RuntimeException e) {
        return switch (code) {
            case NOT_FOUND -> NOT_FOUND_DETAIL;
            case UNAVAILABLE -> UNAVAILABLE_DETAIL;
            case FORBIDDEN -> "Not allowed";
            default -> e.getMessage();
        };
    }

    static Long retryAfterSeconds(RuntimeException e) {
        return e instanceof SendRateLimitedException limited ? Math.max(1, limited.retryAfter().toSeconds()) : null;
    }
}
