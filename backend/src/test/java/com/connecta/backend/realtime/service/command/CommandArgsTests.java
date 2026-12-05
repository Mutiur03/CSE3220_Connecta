package com.connecta.backend.realtime.service.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.connecta.backend.inbox.domain.ConversationStatus;
import com.connecta.backend.realtime.service.command.exception.InvalidCommandException;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class CommandArgsTests {
    private static CommandArgs args(String json) {
        return new CommandArgs(JsonMapper.builder().build().readTree(json));
    }

    @Nested
    class Ids {
        @Test
        void readsARequiredId() {
            UUID id = UUID.randomUUID();

            assertThat(args("{\"id\":\"" + id + "\"}").uuid("id")).isEqualTo(id);
        }

        @Test
        void aMissingOrMalformedRequiredIdIsInvalid() {
            assertThatThrownBy(() -> args("{}").uuid("id")).isInstanceOf(InvalidCommandException.class);
            assertThatThrownBy(() -> args("{\"id\":\"x\"}").uuid("id")).isInstanceOf(InvalidCommandException.class);
            assertThatThrownBy(() -> args("{\"id\":5}").uuid("id")).isInstanceOf(InvalidCommandException.class);
        }

        @Test
        void anOptionalIdMayBeNullOrAbsent() {
            assertThat(args("{\"id\":null}").optionalUuid("id")).isNull();
            assertThat(args("{}").optionalUuid("id")).isNull();
        }
    }

    @Nested
    class Values {
        @Test
        void readsEnumsAndRefusesUnknownOnes() {
            assertThat(args("{\"s\":\"CLOSED\"}").requiredEnum("s", ConversationStatus.class))
                    .isEqualTo(ConversationStatus.CLOSED);
            assertThatThrownBy(() -> args("{\"s\":\"GONE\"}").optionalEnum("s", ConversationStatus.class))
                    .isInstanceOf(InvalidCommandException.class);
            assertThatThrownBy(() -> args("{}").requiredEnum("s", ConversationStatus.class))
                    .isInstanceOf(InvalidCommandException.class);
        }

        @Test
        void aBooleanMustBeABoolean() {
            assertThat(args("{\"b\":true}").bool("b")).isTrue();
            assertThatThrownBy(() -> args("{\"b\":\"true\"}").bool("b")).isInstanceOf(InvalidCommandException.class);
        }

        @Test
        void messageTextIsStrippedAndKeptWithinTheReplyLimit() {
            assertThat(args("{\"t\":\"  hi  \"}").messageText("t")).isEqualTo("hi");
            assertThatThrownBy(() -> args("{\"t\":\"   \"}").messageText("t"))
                    .isInstanceOf(InvalidCommandException.class);
            assertThatThrownBy(() -> args("{\"t\":\"" + "x".repeat(1001) + "\"}").messageText("t"))
                    .isInstanceOf(InvalidCommandException.class);
        }
    }

    @Nested
    class Paging {
        @Test
        void defaultsToTheRestDefaults() {
            assertThat(args("{}").page()).isZero();
            assertThat(args("{}").size()).isEqualTo(20);
        }

        @Test
        void refusesAPageSizeOutsideTheRestLimits() {
            assertThatThrownBy(() -> args("{\"size\":101}").size()).isInstanceOf(InvalidCommandException.class);
            assertThatThrownBy(() -> args("{\"size\":0}").size()).isInstanceOf(InvalidCommandException.class);
            assertThatThrownBy(() -> args("{\"page\":-1}").page()).isInstanceOf(InvalidCommandException.class);
        }
    }
}
