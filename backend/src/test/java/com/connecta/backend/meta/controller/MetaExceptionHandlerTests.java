package com.connecta.backend.meta.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.connecta.backend.meta.service.oauth.exception.InvalidOAuthStateException;
import com.connecta.backend.meta.service.webhook.exception.InvalidWebhookSignatureException;
import com.connecta.backend.meta.service.webhook.exception.MalformedWebhookException;
import com.connecta.backend.meta.service.oauth.exception.MetaAuthorizationFailedException;
import com.connecta.backend.meta.service.graph.exception.MetaNotConfiguredException;
import com.connecta.backend.meta.service.oauth.exception.MetaPageNotAllowedException;
import com.connecta.backend.meta.service.webhook.exception.WebhookVerificationFailedException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

class MetaExceptionHandlerTests {
    private final MetaExceptionHandler handler = new MetaExceptionHandler();

    @Test
    void metaNotConfiguredIs503() {
        assertStatus(handler.notConfigured(new MetaNotConfiguredException()), HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void anInvalidOAuthStateIs400() {
        assertStatus(handler.invalidState(new InvalidOAuthStateException()), HttpStatus.BAD_REQUEST);
    }

    @Test
    void aFailedAuthorizationIs502WithAGenericDetail() {
        ProblemDetail problem = handler.authorizationFailed(
                new MetaAuthorizationFailedException("token endpoint said secret-detail"));

        assertStatus(problem, HttpStatus.BAD_GATEWAY);
        assertThat(problem.getDetail()).doesNotContain("secret-detail");
    }

    @Test
    void aPageOutsideTheGrantIs422() {
        assertStatus(handler.pageNotAllowed(new MetaPageNotAllowedException()), HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void aBadWebhookSignatureIs401() {
        assertStatus(handler.invalidSignature(new InvalidWebhookSignatureException()), HttpStatus.UNAUTHORIZED);
    }

    @Test
    void aMalformedWebhookIs400() {
        assertStatus(handler.malformedWebhook(new MalformedWebhookException()), HttpStatus.BAD_REQUEST);
    }

    @Test
    void aFailedWebhookVerificationIs403() {
        assertStatus(handler.verificationFailed(new WebhookVerificationFailedException()), HttpStatus.FORBIDDEN);
    }

    private static void assertStatus(ProblemDetail problem, HttpStatus expected) {
        assertThat(problem.getStatus()).isEqualTo(expected.value());
        assertThat(problem.getDetail()).isNotBlank();
    }
}
