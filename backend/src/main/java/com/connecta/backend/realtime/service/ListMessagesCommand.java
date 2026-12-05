package com.connecta.backend.realtime.service;

import com.connecta.backend.inbox.service.MessageHistoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** {@code {conversationId, page, size}}: one page of a thread, newest first, as {@code GET .../messages}. Any member. */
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
