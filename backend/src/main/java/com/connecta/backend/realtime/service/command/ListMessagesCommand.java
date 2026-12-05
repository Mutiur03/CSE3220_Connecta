package com.connecta.backend.realtime.service.command;

import com.connecta.backend.inbox.service.inbound.MessageHistoryService;
import com.connecta.backend.realtime.service.session.RealtimeGrant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ListMessagesCommand implements RealtimeCommand {
    static final String NAME = "messages.list";

    private final MessageHistoryService history;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Object run(RealtimeGrant grant, CommandArgs args) {
        return history.list(RealtimeCommand.subject(grant), grant.organizationId(), args.uuid("conversationId"),
                args.page(), args.size());
    }
}
