package com.connecta.backend.realtime.service;

import com.connecta.backend.inbox.service.ConversationDetailService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** {@code {conversationId}}: the thread header, as {@code GET .../conversations/{id}}. Any member. */
@Component
@RequiredArgsConstructor
public class GetConversationCommand implements RealtimeCommand {

    static final String NAME = "conversation.get";

    private final ConversationDetailService conversations;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Object run(RealtimeGrant grant, CommandArgs args) {
        return conversations.get(RealtimeCommand.subject(grant), grant.organizationId(), args.uuid("conversationId"));
    }
}
