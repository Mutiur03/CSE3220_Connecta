package com.connecta.backend.realtime.controller;

import com.connecta.backend.config.RealtimeProperties;
import com.connecta.backend.realtime.dto.SendReply;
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
 * Two client frames: {@code ping}, answered with {@code {"type":"pong"}}, and a reply send
 * {@code {"type":"send","clientMessageId":"...","conversationId":"...","text":"..."}}, answered to this session
 * only with {@code send.ack} or {@code send.error} (see {@link SendReply}). Both count as activity. A frame above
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

    private final RealtimeSessionRegistry registry;
    private final RealtimeProperties properties;
    private final RealtimeSendService sends;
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
        parseSend(message.getPayload()).ifPresent(frame -> {
            RealtimeGrant grant = (RealtimeGrant) session.getAttributes().get(TicketHandshakeInterceptor.ATTR_GRANT);
            registry.sendTo(session.getId(), toJson(sends.send(grant, frame)));
        });
    }

    /** The send frame, or empty for anything else (an unknown or malformed frame is ignored, as before). */
    private Optional<RealtimeSendService.Frame> parseSend(String payload) {
        try {
            JsonNode node = json.readTree(payload);
            if (!node.isObject() || !SEND.equals(node.path("type").asString(null))) {
                return Optional.empty();
            }
            return Optional.of(new RealtimeSendService.Frame(node.path("clientMessageId").asString(null),
                    node.path("conversationId").asString(null), node.path("text").asString(null)));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private String toJson(SendReply reply) {
        return json.writeValueAsString(reply);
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
