package com.connecta.backend.realtime.service.listener;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.connecta.backend.auth.service.session.SessionsRevokedEvent;
import com.connecta.backend.realtime.service.session.RealtimeSessionRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SessionRealtimeListenerTests {
    private final RealtimeSessionRegistry registry = mock(RealtimeSessionRegistry.class);
    private final SessionRealtimeListener listener = new SessionRealtimeListener(registry);
    private final SessionsRevokedEvent event = new SessionsRevokedEvent(UUID.randomUUID(), UUID.randomUUID(), null);

    @Test
    void aRevokeClosesTheMatchingSockets() {
        listener.onSessionsRevoked(event);

        verify(registry).closeSessionsOf(event.userId(), event.onlySessionId(), event.exceptSessionId(),
                RealtimeSessionRegistry.ACCESS_REVOKED);
    }

    @Test
    void aCloseProblemNeverReachesThePublisher() {
        doThrow(new IllegalStateException("boom")).when(registry).closeSessionsOf(event.userId(),
                event.onlySessionId(), event.exceptSessionId(), RealtimeSessionRegistry.ACCESS_REVOKED);

        assertDoesNotThrow(() -> listener.onSessionsRevoked(event));
    }
}
