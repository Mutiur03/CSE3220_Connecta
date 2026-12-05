package com.connecta.backend.realtime.service.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.connecta.backend.auth.service.session.SessionService;
import com.connecta.backend.inbox.service.conversation.ConversationNotFoundException;
import com.connecta.backend.realtime.dto.CommandReply;
import com.connecta.backend.realtime.dto.RealtimeErrorCode;
import com.connecta.backend.realtime.service.session.RealtimeGrant;
import com.connecta.backend.user.service.UserService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

class RealtimeCommandServiceTests {
    private final SessionService sessions = mock(SessionService.class);
    private final UserService users = mock(UserService.class);
    private final UUID userId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();
    private final RealtimeGrant grant = new RealtimeGrant(UUID.randomUUID(), userId, Instant.now(), sessionId);
    private final CommandArgs noArgs = new CommandArgs(JsonMapper.builder().build().readTree("{}"));

    private static RealtimeCommand command(String name, BiFunction<RealtimeGrant, CommandArgs, Object> body) {
        return new RealtimeCommand() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Object run(RealtimeGrant grant, CommandArgs args) {
                return body.apply(grant, args);
            }
        };
    }

    private RealtimeCommandService service(RealtimeCommand... commands) {
        return new RealtimeCommandService(List.of(commands), sessions, users);
    }

    private void liveAs(String... roles) {
        when(sessions.isLive(sessionId)).thenReturn(true);
        when(users.enabledRoleNames(userId)).thenReturn(Optional.of(Set.of(roles)));
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Nested
    class Dispatch {
        @Test
        void runsTheNamedCommandAndEchoesTheRequestId() {
            liveAs("AGENT");

            CommandReply reply = service(command("a.b", (g, a) -> 42)).run(grant, new RealtimeCommandService.Frame(
                    "r-1", "a.b", noArgs));

            assertThat(reply).isEqualTo(CommandReply.result("r-1", 42));
        }

        @Test
        void runsWithTheUsersCurrentRolesAndRestoresTheContextAfter() {
            liveAs("ADMIN");
            List<String> seen = new java.util.ArrayList<>();

            service(command("a.b", (g, a) -> {
                SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority).forEach(seen::add);
                return null;
            })).run(grant, new RealtimeCommandService.Frame("r-1", "a.b", noArgs));

            assertThat(seen).containsExactly("ROLE_ADMIN");
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        }
    }

    @Nested
    class Refusals {
        @Test
        void aMissingOrMalformedRequestIdIsInvalid() {
            RealtimeCommandService service = service(command("a.b", (g, a) -> 1));

            assertThat(service.run(grant, new RealtimeCommandService.Frame(null, "a.b", noArgs)).code())
                    .isEqualTo("INVALID");
            assertThat(service.run(grant, new RealtimeCommandService.Frame("bad id!", "a.b", noArgs)).code())
                    .isEqualTo("INVALID");
        }

        @Test
        void anUnknownCommandIsInvalid() {
            CommandReply reply = service().run(grant, new RealtimeCommandService.Frame("r-1", "nope", noArgs));

            assertThat(reply).isEqualTo(CommandReply.error("r-1", RealtimeErrorCode.INVALID, "Unknown command"));
        }

        @Test
        void aRevokedSignInSessionIsForbiddenAndRunsNothing() {
            when(sessions.isLive(sessionId)).thenReturn(false);

            CommandReply reply = service(command("a.b", (g, a) -> 1)).run(grant,
                    new RealtimeCommandService.Frame("r-1", "a.b", noArgs));

            assertThat(reply.code()).isEqualTo("FORBIDDEN");
            verifyNoInteractions(users);
        }

        @Test
        void aDisabledAccountIsForbidden() {
            when(sessions.isLive(sessionId)).thenReturn(true);
            when(users.enabledRoleNames(userId)).thenReturn(Optional.empty());

            CommandReply reply = service(command("a.b", (g, a) -> 1)).run(grant,
                    new RealtimeCommandService.Frame("r-1", "a.b", noArgs));

            assertThat(reply.code()).isEqualTo("FORBIDDEN");
        }

        @Test
        void aServiceFailureBecomesItsCodeWithoutLeakingDetail() {
            liveAs("AGENT");

            CommandReply reply = service(command("a.b", (g, a) -> {
                throw new ConversationNotFoundException();
            })).run(grant, new RealtimeCommandService.Frame("r-1", "a.b", noArgs));

            assertThat(reply).isEqualTo(CommandReply.error("r-1", RealtimeErrorCode.NOT_FOUND, "Not found"));
        }

        @Test
        void anUnexpectedFailureIsUnavailable() {
            liveAs("AGENT");

            CommandReply reply = service(command("a.b", (g, a) -> {
                throw new IllegalStateException("db password is hunter2");
            })).run(grant, new RealtimeCommandService.Frame("r-1", "a.b", noArgs));

            assertThat(reply.code()).isEqualTo("UNAVAILABLE");
            assertThat(reply.detail()).doesNotContain("hunter2");
        }
    }
}
