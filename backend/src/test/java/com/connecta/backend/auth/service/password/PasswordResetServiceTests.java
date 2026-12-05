package com.connecta.backend.auth.service.password;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.auth.domain.PasswordResetToken;
import com.connecta.backend.auth.repository.PasswordResetTokenRepository;
import com.connecta.backend.auth.service.password.exception.InvalidPasswordResetTokenException;
import com.connecta.backend.auth.service.session.SessionService;
import com.connecta.backend.config.PasswordResetProperties;
import com.connecta.backend.org.service.invitation.InvitationTokenGenerator;
import com.connecta.backend.support.TestUsers;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.service.UserService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTests {
    static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");
    static final Duration TTL = Duration.ofHours(1);
    static final String NEW_PASSWORD = "brand-new-password";

    @Mock
    UserService users;

    @Mock
    PasswordResetTokenRepository tokens;

    @Mock
    SessionService sessions;

    @Mock
    ApplicationEventPublisher events;

    final InvitationTokenGenerator generator = new InvitationTokenGenerator();
    final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    PasswordResetService service;
    User jane;

    @BeforeEach
    void setUp() {
        service = new PasswordResetService(users, tokens, generator, new PasswordResetProperties(TTL), encoder,
                sessions, events, Clock.fixed(NOW, ZoneOffset.UTC));
        jane = TestUsers.user("jane@example.com", Roles.AGENT);
    }

    @Nested
    class Request {
        @Test
        void storesOnlyTheHashAndPublishesTheRawTokenForTheMail() {
            when(users.findByEmail("jane@example.com")).thenReturn(Optional.of(jane));

            service.request("  Jane@Example.com ");

            ArgumentCaptor<PasswordResetToken> saved = ArgumentCaptor.forClass(PasswordResetToken.class);
            verify(tokens).deleteAllForUser(jane.getId());
            verify(tokens).save(saved.capture());
            ArgumentCaptor<PasswordResetRequestedEvent> event =
                    ArgumentCaptor.forClass(PasswordResetRequestedEvent.class);
            verify(events).publishEvent(event.capture());
            assertEquals(generator.hash(event.getValue().token()), saved.getValue().getTokenHash());
            assertEquals(NOW.plus(TTL), saved.getValue().getExpiresAt());
            assertEquals("jane@example.com", event.getValue().email());
            assertFalse(event.getValue().toString().contains(event.getValue().token()));
        }

        @Test
        void anUnknownEmailDoesNothing() {
            when(users.findByEmail("ghost@example.com")).thenReturn(Optional.empty());

            service.request("ghost@example.com");

            verify(tokens, never()).save(any());
            verify(events, never()).publishEvent(any(Object.class));
        }

        @Test
        void aDisabledAccountDoesNothing() {
            jane.disable();
            when(users.findByEmail("jane@example.com")).thenReturn(Optional.of(jane));

            service.request("jane@example.com");

            verify(tokens, never()).save(any());
            verify(events, never()).publishEvent(any(Object.class));
        }
    }

    @Nested
    class Reset {
        private PasswordResetToken token(String raw, Instant expiresAt) {
            PasswordResetToken token = new PasswordResetToken(jane, generator.hash(raw), expiresAt, NOW);
            TestUsers.set(token, "id", UUID.randomUUID());
            when(tokens.findByTokenHash(generator.hash(raw))).thenReturn(Optional.of(token));
            return token;
        }

        @Test
        void setsTheNewPasswordAndSignsEveryDeviceOut() {
            PasswordResetToken token = token("raw", NOW.plusSeconds(60));
            when(tokens.consume(token.getId())).thenReturn(1);

            service.reset("raw", NEW_PASSWORD);

            ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
            verify(users).changePasswordHash(any(User.class), hash.capture());
            assertTrue(encoder.matches(NEW_PASSWORD, hash.getValue()));
            verify(tokens).deleteAllForUser(jane.getId());
            verify(sessions).revokeAll(jane.getId());
        }

        @Test
        void anUnknownTokenIsRejected() {
            when(tokens.findByTokenHash(generator.hash("nope"))).thenReturn(Optional.empty());

            assertThrows(InvalidPasswordResetTokenException.class, () -> service.reset("nope", NEW_PASSWORD));
            verify(users, never()).changePasswordHash(any(), any());
        }

        @Test
        void anExpiredTokenIsRejected() {
            token("raw", NOW);

            assertThrows(InvalidPasswordResetTokenException.class, () -> service.reset("raw", NEW_PASSWORD));
            verify(users, never()).changePasswordHash(any(), any());
            verify(sessions, never()).revokeAll(any());
        }

        @Test
        void aTokenUsedByAConcurrentRequestIsRejected() {
            PasswordResetToken token = token("raw", NOW.plusSeconds(60));
            when(tokens.consume(token.getId())).thenReturn(0);

            assertThrows(InvalidPasswordResetTokenException.class, () -> service.reset("raw", NEW_PASSWORD));
            verify(users, never()).changePasswordHash(any(), any());
        }

        @Test
        void aDisabledAccountCannotResetItsPassword() {
            token("raw", NOW.plusSeconds(60));
            jane.disable();

            assertThrows(InvalidPasswordResetTokenException.class, () -> service.reset("raw", NEW_PASSWORD));
            verify(users, never()).changePasswordHash(any(), any());
        }
    }
}
