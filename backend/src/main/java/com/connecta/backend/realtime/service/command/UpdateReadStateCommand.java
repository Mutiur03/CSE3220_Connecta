package com.connecta.backend.realtime.service.command;

import com.connecta.backend.inbox.service.conversation.ConversationDetailService;
import com.connecta.backend.realtime.service.session.RealtimeGrant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UpdateReadStateCommand implements RealtimeCommand {
    static final String NAME = "conversation.read-state";

    private final ConversationDetailService conversations;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Object run(RealtimeGrant grant, CommandArgs args) {
        conversations.updateReadState(RealtimeCommand.subject(grant), grant.organizationId(),
                args.uuid("conversationId"), args.bool("unread"));
        return null;
    }
}
