package com.connecta.backend.realtime.service.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.service.conversation.ConversationDetailService;
import com.connecta.backend.inbox.service.conversation.ConversationNotFoundException;
import com.connecta.backend.realtime.dto.UploadSlotResponse;
import com.connecta.backend.realtime.service.session.RealtimeGrant;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ReserveUploadCommandTests {
    private final ConversationDetailService conversations = mock(ConversationDetailService.class);
    private final PendingUploads uploads = new PendingUploads(Clock.systemUTC());
    private final RealtimeGrant grant = new RealtimeGrant(UUID.randomUUID(), UUID.randomUUID(), Instant.now());
    private final String subject = grant.userId().toString();
    private final UUID conversationId = UUID.randomUUID();
    private final ReserveUploadCommand command = new ReserveUploadCommand(conversations, uploads);

    private CommandArgs args() {
        return new CommandArgs(JsonMapper.builder().build()
                .readTree("{\"conversationId\":\"" + conversationId + "\"}"));
    }

    @Test
    void hasItsProtocolName() {
        assertThat(command.name()).isEqualTo(ReserveUploadCommand.NAME);
    }

    @Test
    void givesASlotForTheCallersConversation() {
        Conversation conversation = mock(Conversation.class);
        when(conversation.getId()).thenReturn(conversationId);
        when(conversations.find(subject, grant.organizationId(), conversationId)).thenReturn(conversation);

        UploadSlotResponse slot = (UploadSlotResponse) command.run(grant, args());

        assertThat(slot.expiresInSeconds()).isEqualTo(PendingUploads.SLOT_TTL.toSeconds());
        assertThat(uploads.fill(slot.uploadId(), new com.connecta.backend.inbox.service.outbound.AttachmentUpload(
                new byte[] {1}, "image/png", "a.png"))).isTrue();
    }

    @Test
    void anotherOrganizationsConversationGetsNoSlot() {
        when(conversations.find(subject, grant.organizationId(), conversationId))
                .thenThrow(new ConversationNotFoundException());

        assertThatThrownBy(() -> command.run(grant, args())).isInstanceOf(ConversationNotFoundException.class);
    }
}
