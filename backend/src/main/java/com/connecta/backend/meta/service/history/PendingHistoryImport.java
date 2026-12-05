package com.connecta.backend.meta.service.history;

import com.connecta.backend.inbox.domain.Channel;
import java.util.UUID;

public record PendingHistoryImport(Channel channel, UUID accountId, UUID organizationId) {
    public PendingHistoryImport(Channel channel, UUID accountId) {
        this(channel, accountId, null);
    }
}
