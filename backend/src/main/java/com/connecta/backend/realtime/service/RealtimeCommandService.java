package com.connecta.backend.realtime.service;

import com.connecta.backend.auth.service.AccountNotAvailableException;
import com.connecta.backend.auth.service.SessionService;
import com.connecta.backend.realtime.dto.CommandReply;
import com.connecta.backend.realtime.dto.RealtimeErrorCode;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.service.UserService;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * Runs one socket command for a session: finds the {@link RealtimeCommand} by name, checks that the sign-in session
 * is still live, runs it as the socket's user and turns the outcome into a {@link CommandReply}. The user's current
 * roles are put in the security context for the call, so a service's {@code @PreAuthorize} rule holds over the
 * socket exactly as over REST. Role rule per command: the one its service states.
 */
@Service
@Slf4j
public class RealtimeCommandService {

    /** Request ids are the client's own: short, safe characters only, echoed back verbatim. */
    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final Map<String, RealtimeCommand> commands;
    private final SessionService sessions;
    private final UserService users;

    public RealtimeCommandService(List<RealtimeCommand> commands, SessionService sessions, UserService users) {
        this.commands = commands.stream().collect(Collectors.toUnmodifiableMap(RealtimeCommand::name,
                Function.identity()));
        this.sessions = sessions;
        this.users = users;
    }

    /** One command frame's fields as the client sent them; any may be null when the frame was malformed. */
    public record Frame(String id, String name, CommandArgs args) {
    }

    public CommandReply run(RealtimeGrant grant, Frame frame) {
        String id = frame.id();
        if (id == null || !REQUEST_ID.matcher(id).matches()) {
            return CommandReply.error(null, RealtimeErrorCode.INVALID, "A command needs an id");
        }
        RealtimeCommand command = frame.name() == null ? null : commands.get(frame.name());
        if (command == null) {
            return CommandReply.error(id, RealtimeErrorCode.INVALID, "Unknown command");
        }
        if (grant.sessionId() != null && !sessions.isLive(grant.sessionId())) {
            return CommandReply.error(id, RealtimeErrorCode.FORBIDDEN, "Session ended, sign in again");
        }
        try {
            return CommandReply.result(id, runAs(grant, command, frame.args()));
        } catch (RuntimeException e) {
            RealtimeErrorCode code = RealtimeFailures.codeOf(e);
            if (code == RealtimeErrorCode.UNAVAILABLE) {
                log.warn("Socket command {} failed: {}", command.name(), e.getClass().getSimpleName());
            }
            return CommandReply.error(id, code, RealtimeFailures.detailOf(code, e));
        }
    }

    private Object runAs(RealtimeGrant grant, RealtimeCommand command, CommandArgs args) {
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication(grant));
        SecurityContextHolder.setContext(context);
        try {
            return command.run(grant, args);
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    private UsernamePasswordAuthenticationToken authentication(RealtimeGrant grant) {
        List<SimpleGrantedAuthority> authorities = users.enabledRoleNames(grant.userId())
                .orElseThrow(AccountNotAvailableException::new).stream()
                .map(role -> new SimpleGrantedAuthority(Roles.AUTHORITY_PREFIX + role))
                .toList();
        return UsernamePasswordAuthenticationToken.authenticated(grant.userId().toString(), null, authorities);
    }
}
