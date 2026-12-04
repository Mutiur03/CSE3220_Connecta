package com.connecta.backend.realtime.service;

import com.connecta.backend.auth.service.SessionsRevokedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Observer: when sessions are revoked, closes the live sockets that were opened with them, once the change is
 * committed. It never throws, so a close problem cannot affect the publisher.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SessionRealtimeListener {

    private final RealtimeSessionRegistry registry;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSessionsRevoked(SessionsRevokedEvent event) {
        try {
            registry.closeSessionsOf(event.userId(), event.onlySessionId(), event.exceptSessionId(),
                    RealtimeSessionRegistry.ACCESS_REVOKED);
        } catch (RuntimeException e) {
            log.warn("Closing realtime sessions failed for user {}", event.userId(), e);
        }
    }
}
