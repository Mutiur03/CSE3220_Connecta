package com.connecta.backend.realtime.service.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.connecta.backend.inbox.service.conversation.ConversationQueryService;
import com.connecta.backend.realtime.service.command.exception.InvalidCommandException;
import com.connecta.backend.realtime.service.session.RealtimeGrant;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ListConversationsCommandTests {
    private final ConversationQueryService service = mock(ConversationQueryService.class);
    private final RealtimeGrant grant = new RealtimeGrant(UUID.randomUUID(), UUID.randomUUID(), Instant.now());
    private final String subject = grant.userId().toString();
    private final UUID conversationId = UUID.randomUUID();
    private final UUID otherId = UUID.randomUUID();
    private final ListConversationsCommand command = new ListConversationsCommand(service);

    private CommandArgs args(String json) {
        return new CommandArgs(JsonMapper.builder().build().readTree(json
                .replace("CONV", conversationId.toString()).replace("OTHER", otherId.toString())));
    }

    @Test
    void hasItsProtocolName() {
        assertThat(command.name()).isEqualTo(ListConversationsCommand.NAME);
    }

    @Test
    void callsTheServiceAsTheSocketsUserInTheSocketsOrganization() {
        command.run(grant, args("{\"channel\":\"INSTAGRAM\",\"q\":\"ann\",\"status\":\"OPEN\",\"assignee\":\"ME\",\"page\":1}"));

        org.mockito.Mockito.verify(service).list(subject, grant.organizationId(), new com.connecta.backend.inbox.service.conversation.ConversationFilter(com.connecta.backend.inbox.domain.Channel.INSTAGRAM, "ann", com.connecta.backend.inbox.domain.ConversationStatus.OPEN, com.connecta.backend.inbox.service.assignment.AssigneeScope.ME), 1, 20);
    }

    @Test
    void aMissingArgumentIsInvalidAndCallsNothing() {
        assertThatThrownBy(() -> command.run(grant, args("{\"channel\":\"FAX\"}"))).isInstanceOf(InvalidCommandException.class);
        verifyNoInteractions(service);
    }
}
