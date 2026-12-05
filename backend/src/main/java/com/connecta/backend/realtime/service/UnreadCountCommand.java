package com.connecta.backend.realtime.service;

import com.connecta.backend.inbox.service.conversation.ConversationQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UnreadCountCommand implements RealtimeCommand {
    static final String NAME = "conversations.unread-count";

    private final ConversationQueryService conversations;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Object run(RealtimeGrant grant, CommandArgs args) {
        return conversations.unreadCount(RealtimeCommand.subject(grant), grant.organizationId());
    }
}
