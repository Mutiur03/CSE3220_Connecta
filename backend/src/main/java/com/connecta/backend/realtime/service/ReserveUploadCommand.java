package com.connecta.backend.realtime.service;

import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.service.ConversationDetailService;
import com.connecta.backend.realtime.dto.UploadSlotResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * {@code {conversationId}}: a slot to put one file into before sending it as a reply (see {@link PendingUploads}).
 * Any member of the organization; another organization's conversation is NOT_FOUND.
 */
@Component
@RequiredArgsConstructor
public class ReserveUploadCommand implements RealtimeCommand {

    static final String NAME = "attachments.upload-slot";

    private final ConversationDetailService conversations;
    private final PendingUploads uploads;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Object run(RealtimeGrant grant, CommandArgs args) {
        Conversation conversation = conversations.find(RealtimeCommand.subject(grant), grant.organizationId(),
                args.uuid("conversationId"));
        return new UploadSlotResponse(uploads.reserve(grant.organizationId(), grant.userId(), conversation.getId()),
                PendingUploads.SLOT_TTL.toSeconds());
    }
}
