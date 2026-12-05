package com.connecta.backend.realtime.service.command;

import com.connecta.backend.inbox.service.assignment.ConversationAssignmentService;
import com.connecta.backend.realtime.service.session.RealtimeGrant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AssignConversationCommand implements RealtimeCommand {
    static final String NAME = "conversation.assign";

    private final ConversationAssignmentService assignments;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Object run(RealtimeGrant grant, CommandArgs args) {
        return assignments.assign(RealtimeCommand.subject(grant), grant.organizationId(),
                args.uuid("conversationId"), args.optionalUuid("membershipId"));
    }
}
