package com.connecta.backend.meta.service.history;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.domain.ConnectedChannelAccount;
import java.util.UUID;

record HistorySource(ConnectedChannelAccount account, UUID accountId, Channel channel, UUID organizationId,
        String externalId, String encryptedToken) {
    @Override
    public String toString() {
        return "HistorySource[" + channel + " " + accountId + "]";
    }
}
