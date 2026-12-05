package com.connecta.backend.auth.service.session;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.auth.repository.RefreshTokenRepository;
import com.connecta.backend.support.TestClock;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class SessionServiceTests {
    @Mock
    RefreshTokenRepository tokens;

    @Mock
    ApplicationEventPublisher events;

    SessionService service;

    private final UUID user = UUID.randomUUID();
    private final UUID session = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new SessionService(tokens, TestClock.FIXED, events);
    }

    @Test
    void touchStampsTheSessionOnlyWhenItsLastStampIsOlderThanTheInterval() {
        service.touch(user, session);

        verify(tokens).touchSession(user, session, TestClock.NOW, TestClock.NOW.minus(SessionService.ACTIVITY_INTERVAL));
    }

    @Nested
    class Revoking {
        @Test
        void oneSessionIsRevokedAndItsSocketsAreToldToClose() {
            when(tokens.revokeSession(user, session, TestClock.NOW)).thenReturn(1);

            service.revoke(user, session);

            verify(events).publishEvent(new SessionsRevokedEvent(user, session, null));
        }

        @Test
        void aSessionThatIsNotThereRevokesNothingAndPublishesNothing() {
            when(tokens.revokeSession(user, session, TestClock.NOW)).thenReturn(0);

            assertThrows(SessionNotFoundException.class, () -> service.revoke(user, session));

            verify(events, never()).publishEvent(any(Object.class));
        }

        @Test
        void allSessionsGoTogether() {
            service.revokeAll(user);

            verify(events).publishEvent(new SessionsRevokedEvent(user, null, null));
        }

        @Test
        void theOthersGoAndTheCurrentOneStays() {
            service.revokeOthers(user, session);

            verify(events).publishEvent(new SessionsRevokedEvent(user, null, session));
        }
    }

    @Nested
    class Liveness {
        @Test
        void aSessionWithALiveTokenIsLive() {
            when(tokens.existsBySessionIdAndRevokedAtIsNullAndExpiresAtAfter(session, TestClock.NOW)).thenReturn(true);

            assertTrue(service.isLive(session));
        }

        @Test
        void aRevokedOrExpiredSessionIsNot() {
            when(tokens.existsBySessionIdAndRevokedAtIsNullAndExpiresAtAfter(session, TestClock.NOW)).thenReturn(false);

            assertFalse(service.isLive(session));
        }
    }
}
