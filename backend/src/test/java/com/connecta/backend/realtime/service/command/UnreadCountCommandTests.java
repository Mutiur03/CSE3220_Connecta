package com.connecta.backend.realtime.service.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.connecta.backend.inbox.service.conversation.ConversationQueryService;
import com.connecta.backend.realtime.service.session.RealtimeGrant;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class UnreadCountCommandTests {
    private final ConversationQueryService service = mock(ConversationQueryService.class);
    private final RealtimeGrant grant = new RealtimeGrant(UUID.randomUUID(), UUID.randomUUID(), Instant.now());
    private final String subject = grant.userId().toString();
    private final UUID conversationId = UUID.randomUUID();
    private final UUID otherId = UUID.randomUUID();
    private final UnreadCountCommand command = new UnreadCountCommand(service);

    private CommandArgs args(String json) {
        return new CommandArgs(JsonMapper.builder().build().readTree(json
                .replace("CONV", conversationId.toString()).replace("OTHER", otherId.toString())));
    }

    @Test
    void hasItsProtocolName() {
        assertThat(command.name()).isEqualTo(UnreadCountCommand.NAME);
    }

    @Test
    void callsTheServiceAsTheSocketsUserInTheSocketsOrganization() {
        Object expected = new com.connecta.backend.inbox.dto.UnreadCountResponse(4);
        when(service.unreadCount(subject, grant.organizationId())).thenReturn((com.connecta.backend.inbox.dto.UnreadCountResponse) expected);

        Object result = command.run(grant, args("{}"));

        assertThat(result).isSameAs(expected);
    }
}
