package com.connecta.backend.meta.service;

import com.connecta.backend.inbox.domain.Channel;
import java.util.UUID;

/**
 * A connected account to read history from: one never imported to the end, or one to sync.
 *
 * @param organizationId the owning organization, used to share the sync fairly between organizations; null when
 *        the caller does not need it
 */
public record PendingHistoryImport(Channel channel, UUID accountId, UUID organizationId) {

    public PendingHistoryImport(Channel channel, UUID accountId) {
        this(channel, accountId, null);
    }
}
