package com.connecta.backend.auth.service.token;

import com.connecta.backend.auth.dto.ClientInfo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.connecta.backend.auth.domain.RefreshToken;
import com.connecta.backend.auth.repository.RefreshTokenRepository;
import com.connecta.backend.config.JwtProperties;
import com.connecta.backend.user.domain.User;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.connecta.backend.auth.service.token.exception.RefreshTokenJustRotatedException;
import com.connecta.backend.auth.service.token.exception.InvalidTokenException;
import com.connecta.backend.auth.service.session.SessionsRevokedEvent;
import com.connecta.backend.auth.service.session.IpLocator;

@Service
@Slf4j
@RequiredArgsConstructor
public class RefreshTokenService {
    public record Issued(User user, String rawToken, UUID sessionId) {
    }

    private static final int TOKEN_BYTES = 32;
    private static final String HASH_ALGORITHM = "SHA-256";

    private static final Duration ROTATION_GRACE = Duration.ofSeconds(10);

    private final RefreshTokenRepository tokens;
    private final JwtProperties props;
    private final Clock clock;
    private final IpLocator ipLocator;
    private final ApplicationEventPublisher events;
    private final SecureRandom random = new SecureRandom();

    @Transactional
    public Issued issue(User user, ClientInfo client) {
        return issue(user, UUID.randomUUID(), client);
    }

    private Issued issue(User user, UUID sessionId, ClientInfo client) {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = clock.instant();
        tokens.save(new RefreshToken(user, hash(raw), now.plus(props.refreshTtl()), now,
                sessionId, client.userAgent(), client.ip(),
                ipLocator.locate(client.ip()).orElse(null)));
        return new Issued(user, raw, sessionId);
    }

    @Transactional(noRollbackFor = InvalidTokenException.class)
    public Issued rotate(String rawToken, ClientInfo client) {
        Instant now = clock.instant();
        RefreshToken stored = tokens.findByTokenHash(hash(rawToken)).orElseThrow(InvalidTokenException::new);
        User user = stored.getUser();
        if (stored.isRevoked()) {
            if (wasRotated(stored)) {
                if (stored.getRevokedAt().plus(ROTATION_GRACE).isAfter(now)) {
                    throw new RefreshTokenJustRotatedException();
                }
                log.warn("Refresh token reuse detected, revoking all sessions of user {}", user.getId());
                tokens.revokeAllForUser(user.getId(), now);
            }
            throw new InvalidTokenException();
        }
        if (stored.isExpired(now) || !user.isEnabled()) {
            stored.revoke(now);
            throw new InvalidTokenException();
        }

        if (tokens.claim(stored.getId(), now) == 0) {
            throw new RefreshTokenJustRotatedException();
        }
        stored.revoke(now);

        tokens.revokeLiveOfSession(stored.getSessionId(), now);
        return issue(user, stored.getSessionId(), client);
    }

    private boolean wasRotated(RefreshToken token) {
        return tokens.existsBySessionIdAndCreatedAtGreaterThanEqualAndIdNot(
                token.getSessionId(), token.getCreatedAt(), token.getId());
    }

    @Transactional
    public void revoke(String rawToken) {
        tokens.findByTokenHash(hash(rawToken)).ifPresent(t -> {
            t.revoke(clock.instant());
            events.publishEvent(new SessionsRevokedEvent(t.getUser().getId(), t.getSessionId(), null));
        });
    }

    public static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance(HASH_ALGORITHM).digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
