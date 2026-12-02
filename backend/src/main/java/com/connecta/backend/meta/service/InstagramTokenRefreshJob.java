package com.connecta.backend.meta.service;

import com.connecta.backend.common.service.AdvisoryLockService;
import com.connecta.backend.config.InstagramTokenRefreshProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.service.MetaOAuthClient.MetaUserToken;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps Instagram connections working: every app.meta.token-refresh.interval, each valid Instagram token that
 * expires within refresh-before (or has no known expiry) and is at least 24 hours old is refreshed for another 60
 * days. No database transaction is held during a Meta call. The new token is stored only if the row still holds the
 * token that was refreshed, so two concurrent runs, or a run racing a reconnect, never both write. One account's
 * failure never stops the others; a token Meta rejects marks the connection invalid. Logs ids, counts and error
 * classes only, never a token.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class InstagramTokenRefreshJob {

    /** Cluster-wide lock name: one instance refreshes at a time. */
    static final String LOCK = "job:instagram-token-refresh";

    /** Meta refreshes a long-lived token only once it is at least this old. */
    static final Duration MIN_TOKEN_AGE = Duration.ofHours(24);

    private final InstagramOAuthClient client;
    private final MetaTokenStore tokens;
    private final TokenCipher cipher;
    private final InstagramTokenRefreshProperties properties;
    private final Clock clock;
    private final MessagingMetrics metrics;
    private final AdvisoryLockService locks;

    @Scheduled(fixedDelayString = "${app.meta.token-refresh.interval:12h}",
            initialDelayString = "${app.meta.token-refresh.interval:12h}")
    void refreshDue() {
        if (properties.enabled()) {
            locks.runExclusively(LOCK, this::refreshLocked);
        }
    }

    private void refreshLocked() {
        Instant now = clock.instant();
        List<MetaConnectedAccount> due;
        try {
            due = tokens.dueForRefresh(now.plus(properties.refreshBefore()), now.minus(MIN_TOKEN_AGE));
        } catch (RuntimeException e) {
            log.warn("Instagram token refresh could not list accounts: {}", e.getClass().getSimpleName());
            return;
        }
        int refreshed = 0;
        int failed = 0;
        for (MetaConnectedAccount account : due) {
            if (refresh(account)) {
                refreshed++;
            } else {
                failed++;
            }
        }
        log.info("Instagram token refresh: {} due, {} refreshed, {} failed", due.size(), refreshed, failed);
    }

    /** Refreshes one account; false when it failed. Never throws, so the next account is still refreshed. */
    private boolean refresh(MetaConnectedAccount account) {
        String oldToken = account.getAccessTokenEncrypted();
        try {
            MetaUserToken fresh = client.refreshToken(cipher.decrypt(oldToken));
            if (!tokens.storeRefreshed(account.getId(), oldToken, cipher.encrypt(fresh.accessToken()),
                    fresh.expiresAt())) {
                log.info("Instagram account {} changed during its token refresh; the stored token is kept",
                        account.getId());
            }
            metrics.tokenRefresh(MessagingMetrics.TokenRefresh.REFRESHED);
            return true;
        } catch (ChannelTokenExpiredException e) {
            metrics.tokenRefresh(MessagingMetrics.TokenRefresh.INVALID);
            markInvalid(account, oldToken);
            return false;
        } catch (RuntimeException e) {
            metrics.tokenRefresh(MessagingMetrics.TokenRefresh.ERROR);
            log.warn("Instagram token refresh of account {} failed: {}", account.getId(),
                    e.getClass().getSimpleName());
            return false;
        }
    }

    private void markInvalid(MetaConnectedAccount account, String rejectedToken) {
        try {
            tokens.markTokenInvalid(Channel.INSTAGRAM, account.getId(), rejectedToken);
        } catch (RuntimeException e) {
            log.warn("Could not mark Instagram account {} invalid: {}", account.getId(),
                    e.getClass().getSimpleName());
        }
    }
}
