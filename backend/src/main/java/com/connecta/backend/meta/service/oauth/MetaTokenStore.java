package com.connecta.backend.meta.service.oauth;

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

@Slf4j
@Service
@RequiredArgsConstructor
public class MetaTokenStore {
    private final MetaConnectedPageRepository pages;
    private final MetaConnectedAccountRepository accounts;
    private final Clock clock;

    @Transactional
    public void markTokenInvalid(Channel channel, UUID connectionId, String rejectedToken) {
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

    @Transactional(readOnly = true)
    List<MetaConnectedAccount> dueForRefresh(Instant refreshBefore, Instant storedBefore) {
        return accounts.findTokensDueForRefresh(MetaConnectedAccount.PLATFORM_INSTAGRAM, refreshBefore,
                storedBefore);
    }

    @Transactional
    boolean storeRefreshed(UUID accountId, String oldToken, String newToken, Instant expiresAt) {
        return accounts.replaceToken(accountId, oldToken, newToken, expiresAt, clock.instant()) > 0;
    }

    @Transactional(readOnly = true)
    public List<MetaConnectedPage> validPages() {
        return pages.findAllByTokenInvalidAtIsNull();
    }

    @Transactional(readOnly = true)
    public List<MetaConnectedAccount> validAccounts() {
        return accounts.findAllByTokenInvalidAtIsNull();
    }

    @Transactional
    public void recordWebhookSubscription(Channel channel, UUID connectionId, String usedToken, Instant failedAt) {
        switch (channel) {
            case MESSENGER -> pages.recordWebhookSubscription(connectionId, usedToken, failedAt);
            case INSTAGRAM -> accounts.recordWebhookSubscription(connectionId, usedToken, failedAt);
        }
    }
}
