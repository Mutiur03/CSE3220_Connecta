package com.connecta.backend.realtime.service;

import com.connecta.backend.inbox.service.ConversationQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** {@code {}}: the organization's unread count for the tab title. Any member. */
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
