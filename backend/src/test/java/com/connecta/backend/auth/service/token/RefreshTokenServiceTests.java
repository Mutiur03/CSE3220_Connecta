package com.connecta.backend.auth.service.token;

import com.connecta.backend.auth.dto.ClientInfo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.auth.domain.RefreshToken;
import com.connecta.backend.auth.repository.RefreshTokenRepository;
import com.connecta.backend.config.JwtProperties;
import com.connecta.backend.support.TestUsers;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Transactional;
import com.connecta.backend.auth.service.token.exception.RefreshTokenJustRotatedException;
import com.connecta.backend.auth.service.token.exception.InvalidTokenException;
import com.connecta.backend.auth.service.session.SessionsRevokedEvent;
import com.connecta.backend.auth.service.AuthService;
import com.connecta.backend.auth.service.session.IpLocator;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTests {
    static final Instant NOW = Instant.parse("2026-11-15T12:00:00Z");
    static final java.util.UUID SESSION = java.util.UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Mock
    RefreshTokenRepository tokens;

    @Mock
    IpLocator ipLocator;

    @Mock
    org.springframework.context.ApplicationEventPublisher events;

    RefreshTokenService service;
    User user;

    @BeforeEach
    void setUp() {
        JwtProperties props = new JwtProperties(
                "unit-test-secret-unit-test-secret-0123456789", "connecta", Duration.ofMinutes(15), Duration.ofDays(7));
        service = new RefreshTokenService(tokens, props, Clock.fixed(NOW, ZoneOffset.UTC), ipLocator, events);
        user = TestUsers.user("jane@example.com", Roles.AGENT);
    }

    private RefreshToken stored(String raw, Instant expiresAt) {
        return new RefreshToken(user, RefreshTokenService.hash(raw), expiresAt, NOW.minusSeconds(60), SESSION, null, null, null);
    }

    @Nested
    class Issue {
        @Test
        void issueStoresOnlyTheHashWithTheConfiguredLifetime() {
            String raw = service.issue(user, ClientInfo.UNKNOWN).rawToken();

            ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
            verify(tokens).save(saved.capture());
            assertEquals(RefreshTokenService.hash(raw), saved.getValue().getTokenHash());
            assertNotEquals(raw, saved.getValue().getTokenHash());
            assertEquals(NOW.plus(Duration.ofDays(7)), saved.getValue().getExpiresAt());
            assertEquals(43, raw.length());
        }

        @Test
        void everyLoginStartsANewSession() {
            assertNotEquals(service.issue(user, ClientInfo.UNKNOWN).sessionId(),
                    service.issue(user, ClientInfo.UNKNOWN).sessionId());
        }

        @Test
        void issuedTokensAreUnique() {
            assertNotEquals(service.issue(user, ClientInfo.UNKNOWN).rawToken(), service.issue(user, ClientInfo.UNKNOWN).rawToken());
        }

    }

    @Nested
    class Rotate {
        @Test
        void rotateRevokesTheOldTokenAndIssuesANewOne() {
            RefreshToken old = stored("old-raw", NOW.plusSeconds(3600));
            when(tokens.findByTokenHash(RefreshTokenService.hash("old-raw"))).thenReturn(Optional.of(old));
            when(tokens.claim(any(), any())).thenReturn(1);

            RefreshTokenService.Issued issued = service.rotate("old-raw", ClientInfo.UNKNOWN);

            assertTrue(old.isRevoked());
            assertEquals(user, issued.user());
            assertNotEquals("old-raw", issued.rawToken());
            verify(tokens).save(any(RefreshToken.class));
        }

        @Test
        void rotateContinuesTheSessionAndRecordsTheClient() {
            RefreshToken old = stored("old-raw", NOW.plusSeconds(3600));
            when(tokens.findByTokenHash(RefreshTokenService.hash("old-raw"))).thenReturn(Optional.of(old));
            when(tokens.claim(any(), any())).thenReturn(1);

            when(ipLocator.locate("203.0.113.9")).thenReturn(Optional.of("Dhaka, Bangladesh"));

            RefreshTokenService.Issued issued = service.rotate("old-raw", new ClientInfo("Firefox", "203.0.113.9"));

            ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
            verify(tokens).save(saved.capture());
            assertEquals(SESSION, issued.sessionId());
            assertEquals(SESSION, saved.getValue().getSessionId());
            assertEquals("Firefox", saved.getValue().getUserAgent());
            assertEquals("203.0.113.9", saved.getValue().getIp());
            assertEquals("Dhaka, Bangladesh", saved.getValue().getLocation());
            assertEquals(NOW, saved.getValue().getLastUsedAt());
        }

        @Test
        void aRequestThatLosesTheRaceIsRejectedAsJustRotatedAndIssuesNothing() {
            RefreshToken old = stored("old-raw", NOW.plusSeconds(3600));
            when(tokens.findByTokenHash(RefreshTokenService.hash("old-raw"))).thenReturn(Optional.of(old));
            when(tokens.claim(any(), any())).thenReturn(0);

            assertThrows(RefreshTokenJustRotatedException.class,
                    () -> service.rotate("old-raw", ClientInfo.UNKNOWN));

            verify(tokens, never()).save(any(RefreshToken.class));
            verify(tokens, never()).revokeLiveOfSession(any(), any());
        }

        @Test
        void aWonRotationRevokesTheOtherLiveTokensOfTheSession() {
            RefreshToken old = stored("old-raw", NOW.plusSeconds(3600));
            when(tokens.findByTokenHash(RefreshTokenService.hash("old-raw"))).thenReturn(Optional.of(old));
            when(tokens.claim(any(), any())).thenReturn(1);

            service.rotate("old-raw", ClientInfo.UNKNOWN);

            verify(tokens).revokeLiveOfSession(SESSION, NOW);
        }

        @Test
        void rotateRejectsUnknownToken() {
            when(tokens.findByTokenHash(any())).thenReturn(Optional.empty());

            assertThrows(InvalidTokenException.class, () -> service.rotate("nope", ClientInfo.UNKNOWN));
            verify(tokens, never()).save(any());
        }

        @Test
        void rotateRejectsAndRevokesExpiredToken() {
            RefreshToken expired = stored("exp-raw", NOW.minusSeconds(1));
            when(tokens.findByTokenHash(RefreshTokenService.hash("exp-raw"))).thenReturn(Optional.of(expired));

            assertThrows(InvalidTokenException.class, () -> service.rotate("exp-raw", ClientInfo.UNKNOWN));
            assertTrue(expired.isRevoked());
            verify(tokens, never()).save(any());
        }

        @Test
        void reusingARevokedTokenRevokesEverySessionOfThatUser() {
            RefreshToken used = stored("used-raw", NOW.plusSeconds(3600));
            used.revoke(NOW.minusSeconds(30));
            when(tokens.findByTokenHash(RefreshTokenService.hash("used-raw"))).thenReturn(Optional.of(used));
            when(tokens.existsBySessionIdAndCreatedAtGreaterThanEqualAndIdNot(any(), any(), any())).thenReturn(true);

            assertThrows(InvalidTokenException.class, () -> service.rotate("used-raw", ClientInfo.UNKNOWN));
            verify(tokens).revokeAllForUser(user.getId(), NOW);
            verify(tokens, never()).save(any());
        }

        @Test
        void replayingATokenRotatedSecondsAgoIsARaceAndRevokesNothing() {
            RefreshToken used = stored("race-raw", NOW.plusSeconds(3600));
            used.revoke(NOW.minusSeconds(2));
            when(tokens.findByTokenHash(RefreshTokenService.hash("race-raw"))).thenReturn(Optional.of(used));
            when(tokens.existsBySessionIdAndCreatedAtGreaterThanEqualAndIdNot(any(), any(), any())).thenReturn(true);

            assertThrows(RefreshTokenJustRotatedException.class,
                    () -> service.rotate("race-raw", ClientInfo.UNKNOWN));
            verify(tokens, never()).revokeAllForUser(any(), any());
            verify(tokens, never()).save(any());
        }

        @Test
        void aTokenRevokedWithoutBeingRotatedIsRejectedAndTouchesNoOtherSession() {
            RefreshToken signedOut = stored("out-raw", NOW.plusSeconds(3600));
            signedOut.revoke(NOW.minusSeconds(30));
            when(tokens.findByTokenHash(RefreshTokenService.hash("out-raw"))).thenReturn(Optional.of(signedOut));
            when(tokens.existsBySessionIdAndCreatedAtGreaterThanEqualAndIdNot(any(), any(), any())).thenReturn(false);

            assertThrows(InvalidTokenException.class, () -> service.rotate("out-raw", ClientInfo.UNKNOWN));
            verify(tokens, never()).revokeAllForUser(any(), any());
            verify(tokens, never()).save(any());
        }

        @Test
        void rotateRejectsTokensOfDisabledUsers() {
            TestUsers.set(user, "enabled", false);
            RefreshToken token = stored("dis-raw", NOW.plusSeconds(3600));
            when(tokens.findByTokenHash(RefreshTokenService.hash("dis-raw"))).thenReturn(Optional.of(token));

            assertThrows(InvalidTokenException.class, () -> service.rotate("dis-raw", ClientInfo.UNKNOWN));
            assertTrue(token.isRevoked());
        }

    }

    @Nested
    class Revoke {
        @Test
        void revokeMarksTheTokenAndIsSafeToRepeat() {
            RefreshToken token = stored("out-raw", NOW.plusSeconds(3600));
            when(tokens.findByTokenHash(RefreshTokenService.hash("out-raw"))).thenReturn(Optional.of(token));

            service.revoke("out-raw");
            Instant firstRevocation = token.getRevokedAt();
            service.revoke("out-raw");

            assertNotNull(firstRevocation);
            assertEquals(firstRevocation, token.getRevokedAt());
        }

        @Test
        void revokePublishesTheEndedSessionSoItsSocketsClose() {
            RefreshToken token = stored("out-raw", NOW.plusSeconds(3600));
            when(tokens.findByTokenHash(RefreshTokenService.hash("out-raw"))).thenReturn(Optional.of(token));

            service.revoke("out-raw");

            verify(events).publishEvent(new SessionsRevokedEvent(token.getUser().getId(), token.getSessionId(), null));
        }

        @Test
        void revokeIgnoresUnknownTokens() {
            when(tokens.findByTokenHash(any())).thenReturn(Optional.empty());

            service.revoke("unknown");
            verify(tokens, never()).save(any());
        }

    }

    @Nested
    class TransactionBoundaries {
        @Test
        void rotationKeepsItsRevocationsWhenTheRequestIsRejected() throws Exception {
            var rotate = RefreshTokenService.class.getMethod("rotate", String.class, ClientInfo.class);
            var refresh = AuthService.class.getMethod("refresh", String.class, ClientInfo.class);

            for (var method : new java.lang.reflect.Method[] {rotate, refresh}) {
                Transactional tx = method.getAnnotation(Transactional.class);
                assertNotNull(tx, method.toString());
                assertEquals(InvalidTokenException.class, tx.noRollbackFor()[0]);
            }
        }

    }
}
