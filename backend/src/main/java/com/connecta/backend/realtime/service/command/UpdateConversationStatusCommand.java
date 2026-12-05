package com.connecta.backend.realtime.service.command;

import com.connecta.backend.inbox.service.conversation.ConversationDetailService;
import com.connecta.backend.inbox.domain.ConversationStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import com.connecta.backend.realtime.service.session.RealtimeGrant;

@Component
@RequiredArgsConstructor
public class UpdateConversationStatusCommand implements RealtimeCommand {
    static final String NAME = "conversation.status";

    private final ConversationDetailService conversations;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Object run(RealtimeGrant grant, CommandArgs args) {
        return conversations.updateStatus(RealtimeCommand.subject(grant), grant.organizationId(),
                args.uuid("conversationId"), args.requiredEnum("status", ConversationStatus.class));
    }
}
