package com.connecta.backend.share.controller;

import com.connecta.backend.inbox.service.conversation.ConversationNotFoundException;
import com.connecta.backend.meta.service.channel.exception.ChannelNotConnectedException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.history.exception.ConversationNotLinkedException;
import com.connecta.backend.meta.service.channel.exception.MessagingWindowClosedException;
import com.connecta.backend.meta.service.oauth.exception.TokenDecryptionException;
import com.connecta.backend.product.service.exception.ProductNotFoundException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackageClasses = ProductShareSearchController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class ProductShareExceptionHandler {
    @ExceptionHandler({ConversationNotFoundException.class, ProductNotFoundException.class})
    ProblemDetail notFound(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler({ChannelNotConnectedException.class, ConversationNotLinkedException.class,
            MessagingWindowClosedException.class, ChannelTokenExpiredException.class})
    ProblemDetail sendRefused(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
    }

    @ExceptionHandler(TokenDecryptionException.class)
    ProblemDetail tokenUnreadable(TokenDecryptionException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY,
                "The channel's stored access could not be read. Reconnect the channel.");
    }
}
