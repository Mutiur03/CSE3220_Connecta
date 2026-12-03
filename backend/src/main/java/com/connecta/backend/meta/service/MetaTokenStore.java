package com.connecta.backend.meta.service;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.meta.repository.MetaConnectedAccountRepository;
import com.connecta.backend.meta.repository.MetaConnectedPageRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The short database steps of token and webhook subscription health, each its own transaction so no Meta call ever
 * runs inside one: mark a connection whose token Meta rejected, list the Instagram tokens due for a refresh and
 * store a refreshed one, list the valid connections and record their webhook subscription outcome.
 * Every write is conditional on the token that was used, so a reconnect in the meantime always wins. Logs ids
 * only, never a token.
 */
@Slf4j
@Service
@RequiredArgsConstructor
class MetaTokenStore {

    private final MetaConnectedPageRepository pages;
    private final MetaConnectedAccountRepository accounts;
    private final Clock clock;

    /** Marks the connection invalid if it still holds {@code rejectedToken} (encrypted, as stored). */
    @Transactional
    void markTokenInvalid(Channel channel, UUID connectionId, String rejectedToken) {
        Instant now = clock.instant();
        int changed = switch (channel) {
            case MESSENGER -> pages.markTokenInvalid(connectionId, rejectedToken, now);
            case INSTAGRAM -> accounts.markTokenInvalid(connectionId, rejectedToken, now);
        };
        if (changed > 0) {
            log.warn("{} connection {} marked invalid: Meta rejected its token, reconnect needed", channel,
                    connectionId);
        }
    }

    /** Valid Instagram tokens that expire before {@code refreshBefore} and were stored before {@code storedBefore}. */
    @Transactional(readOnly = true)
    List<MetaConnectedAccount> dueForRefresh(Instant refreshBefore, Instant storedBefore) {
        return accounts.findTokensDueForRefresh(MetaConnectedAccount.PLATFORM_INSTAGRAM, refreshBefore,
                storedBefore);
    }

    /** Stores the refreshed token; false when the row no longer holds {@code oldToken} (refreshed or reconnected). */
    @Transactional
    boolean storeRefreshed(UUID accountId, String oldToken, String newToken, Instant expiresAt) {
        return accounts.replaceToken(accountId, oldToken, newToken, expiresAt, clock.instant()) > 0;
    }

    /** Every Page whose token still works, across organizations: only the subscription check reads it. */
    @Transactional(readOnly = true)
    List<MetaConnectedPage> validPages() {
        return pages.findAllByTokenInvalidAtIsNull();
    }

    /** Every Instagram account whose token still works, across organizations: only the subscription check reads it. */
    @Transactional(readOnly = true)
    List<MetaConnectedAccount> validAccounts() {
        return accounts.findAllByTokenInvalidAtIsNull();
    }

    /**
     * Records a webhook subscription outcome, {@code failedAt} null when subscribed, if the connection still holds
     * {@code usedToken} (encrypted, as stored).
     */
    @Transactional
    void recordWebhookSubscription(Channel channel, UUID connectionId, String usedToken, Instant failedAt) {
        switch (channel) {
            case MESSENGER -> pages.recordWebhookSubscription(connectionId, usedToken, failedAt);
            case INSTAGRAM -> accounts.recordWebhookSubscription(connectionId, usedToken, failedAt);
        }
    }
}
