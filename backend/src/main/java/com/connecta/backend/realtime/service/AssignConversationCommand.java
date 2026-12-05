package com.connecta.backend.realtime.service;

import com.connecta.backend.inbox.service.ConversationAssignmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** {@code {conversationId, membershipId}} (null unassigns): as {@code POST .../assignment}. ADMIN of the organization. */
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
