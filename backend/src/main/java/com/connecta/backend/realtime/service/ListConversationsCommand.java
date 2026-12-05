package com.connecta.backend.realtime.service;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.ConversationStatus;
import com.connecta.backend.inbox.service.AssigneeScope;
import com.connecta.backend.inbox.service.ConversationFilter;
import com.connecta.backend.inbox.service.ConversationQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** {@code {channel, q, status, assignee, page, size}}: one page of the inbox list, as {@code GET .../conversations}. Any member. */
@Component
@RequiredArgsConstructor
public class ListConversationsCommand implements RealtimeCommand {

    static final String NAME = "conversations.list";

    private final ConversationQueryService conversations;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Object run(RealtimeGrant grant, CommandArgs args) {
        ConversationFilter filter = new ConversationFilter(args.optionalEnum("channel", Channel.class),
                args.optionalText("q"), args.optionalEnum("status", ConversationStatus.class),
                args.optionalEnum("assignee", AssigneeScope.class));
        return conversations.list(RealtimeCommand.subject(grant), grant.organizationId(), filter, args.page(),
                args.size());
    }
}
