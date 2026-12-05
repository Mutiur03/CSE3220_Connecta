package com.connecta.backend.realtime.service.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.connecta.backend.inbox.service.inbound.MessageHistoryService;
import com.connecta.backend.realtime.service.command.exception.InvalidCommandException;
import com.connecta.backend.realtime.service.session.RealtimeGrant;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ListMessagesCommandTests {
    private final MessageHistoryService service = mock(MessageHistoryService.class);
    private final RealtimeGrant grant = new RealtimeGrant(UUID.randomUUID(), UUID.randomUUID(), Instant.now());
    private final String subject = grant.userId().toString();
    private final UUID conversationId = UUID.randomUUID();
    private final UUID otherId = UUID.randomUUID();
    private final ListMessagesCommand command = new ListMessagesCommand(service);

    private CommandArgs args(String json) {
        return new CommandArgs(JsonMapper.builder().build().readTree(json
                .replace("CONV", conversationId.toString()).replace("OTHER", otherId.toString())));
    }

    @Test
    void hasItsProtocolName() {
        assertThat(command.name()).isEqualTo(ListMessagesCommand.NAME);
    }

    @Test
    void callsTheServiceAsTheSocketsUserInTheSocketsOrganization() {
        command.run(grant, args("{\"conversationId\":\"CONV\",\"page\":2,\"size\":50}"));

        org.mockito.Mockito.verify(service).list(subject, grant.organizationId(), conversationId, 2, 50);
    }

    @Test
    void aMissingArgumentIsInvalidAndCallsNothing() {
        assertThatThrownBy(() -> command.run(grant, args("{\"conversationId\":\"CONV\",\"size\":500}"))).isInstanceOf(InvalidCommandException.class);
        verifyNoInteractions(service);
    }
}
