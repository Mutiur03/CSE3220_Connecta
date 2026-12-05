package com.connecta.backend.realtime.controller;

import com.connecta.backend.config.RealtimeProperties;
import com.connecta.backend.realtime.dto.CommandReply;
import com.connecta.backend.realtime.dto.SendReply;
import com.connecta.backend.realtime.service.CommandArgs;
import com.connecta.backend.realtime.service.RealtimeCommandService;
import com.connecta.backend.realtime.service.RealtimeGrant;
import com.connecta.backend.realtime.service.RealtimeSendService;
import com.connecta.backend.realtime.service.RealtimeSessionRegistry;
import java.io.IOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Three client frames: {@code ping}, answered with {@code {"type":"pong"}}; a reply send
 * {@code {"type":"send","clientMessageId":"...","conversationId":"...","text":"..."}}, answered to this session
 * only with {@code send.ack} or {@code send.error} (see {@link SendReply}); and a command
 * {@code {"type":"command","id":"...","name":"...","args":{...}}}, answered to this session only with
 * {@code command.result} or {@code command.error} (see {@link CommandReply}). All count as activity. A frame above
 * the size cap closes the session with 1009, and any other frame is ignored. Everything else the server pushes goes
 * through {@link RealtimeSessionRegistry}.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class InboxWebSocketHandler extends TextWebSocketHandler {

    static final String PING = "ping";
    static final String PONG = "{\"type\":\"pong\"}";
    static final String SEND = "send";
    static final String COMMAND = "command";

    private final RealtimeSessionRegistry registry;
    private final RealtimeProperties properties;
    private final RealtimeSendService sends;
    private final RealtimeCommandService commands;
    private final ObjectMapper json;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        RealtimeGrant grant = (RealtimeGrant) session.getAttributes().get(TicketHandshakeInterceptor.ATTR_GRANT);
        // The decorator makes concurrent sends (a broadcast and a pong) safe and bounds a slow client.
        WebSocketSession safe = new ConcurrentWebSocketSessionDecorator(session,
                (int) properties.sendTimeLimit().toMillis(), properties.sendBufferSizeLimit());
        registry.register(safe, grant.organizationId(), grant.userId(), grant.sessionId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        if (message.getPayloadLength() > properties.maxFrameBytes()) {
            closeQuietly(session);
            return;
        }
        registry.touch(session.getId());
        if (PING.equals(message.getPayload())) {
            registry.sendTo(session.getId(), PONG);
            return;
        }
        parse(message.getPayload()).ifPresent(node -> {
            RealtimeGrant grant = (RealtimeGrant) session.getAttributes().get(TicketHandshakeInterceptor.ATTR_GRANT);
            String type = node.path("type").asString(null);
            if (SEND.equals(type)) {
                registry.sendTo(session.getId(), json.writeValueAsString(sends.send(grant, sendFrame(node))));
            } else if (COMMAND.equals(type)) {
                registry.sendTo(session.getId(), json.writeValueAsString(commands.run(grant, commandFrame(node))));
            }
        });
    }

    /** The frame as a JSON object, or empty for anything else (an unknown or malformed frame is ignored). */
    private Optional<JsonNode> parse(String payload) {
        try {
            return Optional.of(json.readTree(payload)).filter(JsonNode::isObject);
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private static RealtimeSendService.Frame sendFrame(JsonNode node) {
        return new RealtimeSendService.Frame(node.path("clientMessageId").asString(null),
                node.path("conversationId").asString(null), node.path("text").asString(null),
                node.path("uploadId").asString(null));
    }

    private static RealtimeCommandService.Frame commandFrame(JsonNode node) {
        return new RealtimeCommandService.Frame(node.path("id").asString(null), node.path("name").asString(null),
                new CommandArgs(node.path("args")));
    }

    private void closeQuietly(WebSocketSession session) {
        try {
            session.close(CloseStatus.TOO_BIG_TO_PROCESS);
        } catch (IOException e) {
            log.debug("Session {} was already closed", session.getId());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        registry.remove(session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        registry.remove(session.getId());
    }
}
