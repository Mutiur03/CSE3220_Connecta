package com.connecta.backend.realtime.service.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.connecta.backend.inbox.service.conversation.ConversationDetailService;
import com.connecta.backend.realtime.service.command.exception.InvalidCommandException;
import com.connecta.backend.realtime.service.session.RealtimeGrant;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class UpdateReadStateCommandTests {
    private final ConversationDetailService service = mock(ConversationDetailService.class);
    private final RealtimeGrant grant = new RealtimeGrant(UUID.randomUUID(), UUID.randomUUID(), Instant.now());
    private final String subject = grant.userId().toString();
    private final UUID conversationId = UUID.randomUUID();
    private final UUID otherId = UUID.randomUUID();
    private final UpdateReadStateCommand command = new UpdateReadStateCommand(service);

    private CommandArgs args(String json) {
        return new CommandArgs(JsonMapper.builder().build().readTree(json
                .replace("CONV", conversationId.toString()).replace("OTHER", otherId.toString())));
    }

    @Test
    void hasItsProtocolName() {
        assertThat(command.name()).isEqualTo(UpdateReadStateCommand.NAME);
    }

    @Test
    void callsTheServiceAsTheSocketsUserInTheSocketsOrganization() {
        Object result = command.run(grant, args("{\"conversationId\":\"CONV\",\"unread\":true}"));

        org.mockito.Mockito.verify(service).updateReadState(subject, grant.organizationId(), conversationId, true);
        assertThat(result).isNull();
    }

    @Test
    void aMissingArgumentIsInvalidAndCallsNothing() {
        assertThatThrownBy(() -> command.run(grant, args("{\"conversationId\":\"CONV\"}"))).isInstanceOf(InvalidCommandException.class);
        verifyNoInteractions(service);
    }
}
