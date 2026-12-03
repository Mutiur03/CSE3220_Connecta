package com.connecta.backend.inbox.controller;

import com.connecta.backend.file.service.PublicBaseUrlMissingException;
import com.connecta.backend.inbox.service.AttachmentTooLargeException;
import com.connecta.backend.inbox.service.ConversationNotFoundException;
import com.connecta.backend.inbox.service.EmptyAttachmentException;
import com.connecta.backend.inbox.service.UnsupportedAttachmentTypeException;
import com.connecta.backend.meta.service.ChannelDeliveryUnknownException;
import com.connecta.backend.meta.service.ChannelNotConnectedException;
import com.connecta.backend.meta.service.ConversationNotLinkedException;
import com.connecta.backend.meta.service.ChannelSendFailedException;
import com.connecta.backend.meta.service.ChannelThrottledException;
import com.connecta.backend.meta.service.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.MessagingWindowClosedException;
import com.connecta.backend.meta.service.TokenDecryptionException;
import com.connecta.backend.meta.service.UnsupportedAttachmentException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Conversation failures as problem details. Runs before GlobalExceptionHandler, whose catch-all would give a 500. */
@RestControllerAdvice(basePackageClasses = ConversationDetailController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class ConversationDetailExceptionHandler {

    @ExceptionHandler(ConversationNotFoundException.class)
    ProblemDetail notFound(ConversationNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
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

    /** Meta's rate limit: 503 with Retry-After (in seconds) when Meta said how long it lasts. */
    @ExceptionHandler(ChannelThrottledException.class)
    ResponseEntity<ProblemDetail> throttled(ChannelThrottledException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Meta is limiting messages right now. The message was not sent; try again later.");
        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE);
        e.retryAfter().ifPresent(wait -> response.header(HttpHeaders.RETRY_AFTER, Long.toString(wait.toSeconds())));
        return response.body(problem);
    }

    @ExceptionHandler(ChannelSendFailedException.class)
    ProblemDetail sendFailed(ChannelSendFailedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY,
                "Meta could not deliver the message. Try again.");
    }

    @ExceptionHandler(ChannelDeliveryUnknownException.class)
    ProblemDetail deliveryUnknown(ChannelDeliveryUnknownException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.GATEWAY_TIMEOUT,
                "Delivery not confirmed. Check the conversation before sending again.");
    }

    @ExceptionHandler(TokenDecryptionException.class)
    ProblemDetail tokenUnreadable(TokenDecryptionException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY,
                "The channel's stored access could not be read. Reconnect the channel.");
    }
}
