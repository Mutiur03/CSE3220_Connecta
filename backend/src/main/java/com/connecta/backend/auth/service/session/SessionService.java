package com.connecta.backend.auth.service.session;

import com.connecta.backend.auth.domain.RefreshToken;
import com.connecta.backend.auth.repository.RefreshTokenRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SessionService {
    static final Duration ACTIVITY_INTERVAL = Duration.ofMinutes(1);

    private final RefreshTokenRepository tokens;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public Page<RefreshToken> activeSessions(UUID userId, Pageable pageable) {
        return tokens.findByUserIdAndRevokedAtIsNullAndExpiresAtAfter(userId, clock.instant(), pageable);
    }

    @Transactional
    public void touch(UUID userId, UUID sessionId) {
        Instant now = clock.instant();
        tokens.touchSession(userId, sessionId, now, now.minus(ACTIVITY_INTERVAL));
    }

    @Transactional
    public void revoke(UUID userId, UUID sessionId) {
        if (tokens.revokeSession(userId, sessionId, clock.instant()) == 0) {
            throw new SessionNotFoundException();
        }
        events.publishEvent(new SessionsRevokedEvent(userId, sessionId, null));
    }

    @Transactional(readOnly = true)
    public boolean isLive(UUID sessionId) {
        return tokens.existsBySessionIdAndRevokedAtIsNullAndExpiresAtAfter(sessionId, clock.instant());
    }

    @Transactional
    public void revokeAll(UUID userId) {
        tokens.revokeAllForUser(userId, clock.instant());
        events.publishEvent(new SessionsRevokedEvent(userId, null, null));
    }

    @Transactional
    public void revokeOthers(UUID userId, UUID currentSessionId) {
        tokens.revokeOtherSessions(userId, currentSessionId, clock.instant());
        events.publishEvent(new SessionsRevokedEvent(userId, null, currentSessionId));
    }
}
