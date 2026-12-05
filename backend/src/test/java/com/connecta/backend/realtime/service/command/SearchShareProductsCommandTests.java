package com.connecta.backend.realtime.service.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.connecta.backend.realtime.service.command.exception.InvalidCommandException;
import com.connecta.backend.realtime.service.session.RealtimeGrant;
import com.connecta.backend.share.service.ProductShareSearchService;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class SearchShareProductsCommandTests {
    private final ProductShareSearchService service = mock(ProductShareSearchService.class);
    private final RealtimeGrant grant = new RealtimeGrant(UUID.randomUUID(), UUID.randomUUID(), Instant.now());
    private final String subject = grant.userId().toString();
    private final UUID conversationId = UUID.randomUUID();
    private final UUID otherId = UUID.randomUUID();
    private final SearchShareProductsCommand command = new SearchShareProductsCommand(service);

    private CommandArgs args(String json) {
        return new CommandArgs(JsonMapper.builder().build().readTree(json
                .replace("CONV", conversationId.toString()).replace("OTHER", otherId.toString())));
    }

    @Test
    void hasItsProtocolName() {
        assertThat(command.name()).isEqualTo(SearchShareProductsCommand.NAME);
    }

    @Test
    void callsTheServiceAsTheSocketsUserInTheSocketsOrganization() {
        command.run(grant, args("{\"conversationId\":\"CONV\",\"q\":\" mug \"}"));

        org.mockito.Mockito.verify(service).search(subject, grant.organizationId(), conversationId, "mug", 0, 20);
    }

    @Test
    void aMissingArgumentIsInvalidAndCallsNothing() {
        assertThatThrownBy(() -> command.run(grant, args("{}"))).isInstanceOf(InvalidCommandException.class);
        verifyNoInteractions(service);
    }
}
