package com.connecta.backend.inbox.service.conversation;

import com.connecta.backend.inbox.domain.Channel;
import java.util.UUID;

public record ProfileTarget(UUID organizationId, UUID conversationId, Channel channel, String externalId,
        UUID metaPageId, UUID instagramAccountId) {
}
