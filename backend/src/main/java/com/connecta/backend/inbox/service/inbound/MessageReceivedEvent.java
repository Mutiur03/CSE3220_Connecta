package com.connecta.backend.inbox.service.inbound;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.MessageDirection;
import java.util.UUID;

public record MessageReceivedEvent(UUID organizationId, UUID conversationId, UUID messageId, Channel channel,
        MessageDirection direction, boolean newConversation) {
}
