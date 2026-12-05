package com.connecta.backend.inbox.controller;

import com.connecta.backend.file.service.exception.PublicBaseUrlMissingException;
import com.connecta.backend.inbox.service.outbound.exception.AttachmentTooLargeException;
import com.connecta.backend.inbox.service.outbound.exception.ClientMessageIdReusedException;
import com.connecta.backend.inbox.service.conversation.ConversationNotFoundException;
import com.connecta.backend.inbox.service.outbound.exception.EmptyAttachmentException;
import com.connecta.backend.inbox.service.outbound.exception.SendRateLimitedException;
import com.connecta.backend.inbox.service.outbound.exception.UnsupportedAttachmentTypeException;
import com.connecta.backend.meta.service.channel.exception.ChannelNotConnectedException;
import com.connecta.backend.meta.service.history.exception.ConversationNotLinkedException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.channel.exception.MessagingWindowClosedException;
import com.connecta.backend.meta.service.oauth.exception.TokenDecryptionException;
import com.connecta.backend.meta.service.channel.exception.UnsupportedAttachmentException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackageClasses = ConversationDetailController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class ConversationDetailExceptionHandler {
    @ExceptionHandler(ConversationNotFoundException.class)
    ProblemDetail notFound(ConversationNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(ClientMessageIdReusedException.class)
    ProblemDetail clientMessageIdReused(ClientMessageIdReusedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(SendRateLimitedException.class)
    ResponseEntity<ProblemDetail> sendRateLimited(SendRateLimitedException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, e.retryAfter().toSeconds())))
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, e.getMessage()));
    }

    @ExceptionHandler({ChannelNotConnectedException.class, ConversationNotLinkedException.class,
            MessagingWindowClosedException.class, ChannelTokenExpiredException.class})
    ProblemDetail sendRefused(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
    }

    @ExceptionHandler({UnsupportedAttachmentException.class, PublicBaseUrlMissingException.class})
    ProblemDetail attachmentRefused(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
    }

    @ExceptionHandler(EmptyAttachmentException.class)
    ProblemDetail emptyAttachment(EmptyAttachmentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(AttachmentTooLargeException.class)
    ProblemDetail attachmentTooLarge(AttachmentTooLargeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, e.getMessage());
    }

    @ExceptionHandler(UnsupportedAttachmentTypeException.class)
    ProblemDetail unsupportedAttachmentType(UnsupportedAttachmentTypeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNSUPPORTED_MEDIA_TYPE, e.getMessage());
    }

    @ExceptionHandler(TokenDecryptionException.class)
    ProblemDetail tokenUnreadable(TokenDecryptionException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY,
                "The channel's stored access could not be read. Reconnect the channel.");
    }
}
