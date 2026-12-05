package com.connecta.backend.meta.domain;

import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.org.domain.Organization;

public interface ConnectedChannelAccount {
    Organization getOrganization();

    void markWebhookReceived(java.time.Instant at);

    void linkTo(Conversation conversation);
}
