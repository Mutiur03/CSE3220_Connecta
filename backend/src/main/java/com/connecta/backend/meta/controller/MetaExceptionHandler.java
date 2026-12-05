package com.connecta.backend.meta.controller;

import com.connecta.backend.meta.service.channel.exception.ChannelConnectionNotFoundException;
import com.connecta.backend.meta.service.oauth.exception.DataDeletionRequestNotFoundException;
import com.connecta.backend.meta.service.oauth.exception.InvalidOAuthStateException;
import com.connecta.backend.meta.service.oauth.exception.InvalidSignedRequestException;
import com.connecta.backend.meta.service.oauth.exception.MetaAuthorizationFailedException;
import com.connecta.backend.meta.service.graph.exception.MetaNotConfiguredException;
import com.connecta.backend.meta.service.webhook.exception.InvalidWebhookSignatureException;
import com.connecta.backend.meta.service.webhook.exception.MalformedWebhookException;
import com.connecta.backend.meta.service.oauth.exception.MetaPageNotAllowedException;
import com.connecta.backend.meta.service.webhook.exception.WebhookVerificationFailedException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {
    MetaAuthorizationController.class, MetaPageController.class, InstagramConnectionController.class,
    MetaWebhookController.class, MetaUserCallbackController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
class MetaExceptionHandler {
    @ExceptionHandler(MetaNotConfiguredException.class)
    ProblemDetail notConfigured(MetaNotConfiguredException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    }

    @ExceptionHandler(InvalidOAuthStateException.class)
    ProblemDetail invalidState(InvalidOAuthStateException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(MetaAuthorizationFailedException.class)
    ProblemDetail authorizationFailed(MetaAuthorizationFailedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY,
                "Meta could not complete the authorization. Try again.");
    }

    @ExceptionHandler(MetaPageNotAllowedException.class)
    ProblemDetail pageNotAllowed(MetaPageNotAllowedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
    }

    @ExceptionHandler(InvalidWebhookSignatureException.class)
    ProblemDetail invalidSignature(InvalidWebhookSignatureException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }

    @ExceptionHandler(MalformedWebhookException.class)
    ProblemDetail malformedWebhook(MalformedWebhookException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(WebhookVerificationFailedException.class)
    ProblemDetail verificationFailed(WebhookVerificationFailedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.getMessage());
    }

    @ExceptionHandler(ChannelConnectionNotFoundException.class)
    ProblemDetail connectionNotFound(ChannelConnectionNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(InvalidSignedRequestException.class)
    ProblemDetail invalidSignedRequest(InvalidSignedRequestException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }

    @ExceptionHandler(DataDeletionRequestNotFoundException.class)
    ProblemDetail deletionNotFound(DataDeletionRequestNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }
}
