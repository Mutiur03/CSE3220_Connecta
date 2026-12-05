package com.connecta.backend.realtime.service.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import com.connecta.backend.realtime.service.command.exception.InvalidCommandException;
import com.connecta.backend.realtime.service.session.RealtimeGrant;
import com.connecta.backend.share.service.ProductShareService;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ShareProductCommandTests {
    private final ProductShareService service = mock(ProductShareService.class);
    private final RealtimeGrant grant = new RealtimeGrant(UUID.randomUUID(), UUID.randomUUID(), Instant.now());
    private final String subject = grant.userId().toString();
    private final UUID conversationId = UUID.randomUUID();
    private final UUID otherId = UUID.randomUUID();
    private final ShareProductCommand command = new ShareProductCommand(service);

    private CommandArgs args(String json) {
        return new CommandArgs(JsonMapper.builder().build().readTree(json
                .replace("CONV", conversationId.toString()).replace("OTHER", otherId.toString())));
    }

    @Test
    void hasItsProtocolName() {
        assertThat(command.name()).isEqualTo(ShareProductCommand.NAME);
    }

    @Test
    void callsTheServiceAsTheSocketsUserInTheSocketsOrganization() {
        command.run(grant, args("{\"conversationId\":\"CONV\",\"productId\":\"OTHER\",\"text\":\" look \"}"));

        org.mockito.Mockito.verify(service).share(subject, grant.organizationId(), conversationId, otherId, "look");
    }

    @Test
    void aMissingArgumentIsInvalidAndCallsNothing() {
        assertThatThrownBy(() -> command.run(grant, args("{\"conversationId\":\"CONV\",\"productId\":\"OTHER\",\"text\":\"  \"}"))).isInstanceOf(InvalidCommandException.class);
        verifyNoInteractions(service);
    }
}
