package com.connecta.backend.realtime.service.session;

import com.connecta.backend.config.RealtimeProperties;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

@Component
@RequiredArgsConstructor
@Slf4j
public class RealtimeSessionRegistry {
    public static final CloseStatus IDLE_TIMEOUT = new CloseStatus(4001, "Idle timeout");
    public static final CloseStatus ACCESS_REVOKED = new CloseStatus(4003, "Access revoked");
    public static final CloseStatus REPLACED = new CloseStatus(4002, "Too many sessions");

    private record Entry(WebSocketSession session, UUID organizationId, UUID userId, UUID sessionId,
            Instant connectedAt, AtomicReference<Instant> lastSeen) {
    }

    private final RealtimeProperties properties;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    public void register(WebSocketSession session, UUID organizationId, UUID userId) {
        register(session, organizationId, userId, null);
    }

    public synchronized void register(WebSocketSession session, UUID organizationId, UUID userId, UUID sessionId) {
        Instant now = clock.instant();
        List<Entry> own = entries.values().stream().filter(e -> e.userId().equals(userId))
                .sorted(Comparator.comparing(Entry::connectedAt)).toList();
        int excess = own.size() - properties.maxSessionsPerUser() + 1;
        for (int i = 0; i < excess; i++) {
            drop(own.get(i), REPLACED);
        }
        entries.put(session.getId(), new Entry(session, organizationId, userId, sessionId, now, new AtomicReference<>(now)));
        events.publishEvent(new RealtimeConnectionOpened(userId, organizationId));
    }

    public void remove(String sessionId) {
        forget(sessionId);
    }

    private void forget(String sessionId) {
        Entry gone = entries.remove(sessionId);
        if (gone != null) {
            events.publishEvent(new RealtimeConnectionClosed(gone.userId(), gone.organizationId()));
        }
    }

    public void touch(String sessionId) {
        Entry entry = entries.get(sessionId);
        if (entry != null) {
            entry.lastSeen().set(clock.instant());
        }
    }

    public void sendTo(String sessionId, String json) {
        Entry entry = entries.get(sessionId);
        if (entry != null) {
            send(entry, json);
        }
    }

    public void broadcast(UUID organizationId, String json) {
        entries.values().stream().filter(e -> e.organizationId().equals(organizationId))
                .forEach(e -> send(e, json));
    }

    public void closeSessions(UUID organizationId, UUID userId, CloseStatus status) {
        List.copyOf(entries.values()).stream()
                .filter(e -> e.organizationId().equals(organizationId) && e.userId().equals(userId))
                .forEach(e -> drop(e, status));
    }

    public void closeSessionsOf(UUID userId, UUID onlySessionId, UUID exceptSessionId, CloseStatus status) {
        List.copyOf(entries.values()).stream().filter(e -> e.userId().equals(userId))
                .filter(e -> onlySessionId != null ? onlySessionId.equals(e.sessionId())
                        : exceptSessionId == null || !exceptSessionId.equals(e.sessionId()))
                .forEach(e -> drop(e, status));
    }

    public void closeUser(UUID userId, CloseStatus status) {
        List.copyOf(entries.values()).stream().filter(e -> e.userId().equals(userId))
                .forEach(e -> drop(e, status));
    }

    public void closeOrganization(UUID organizationId, CloseStatus status) {
        List.copyOf(entries.values()).stream().filter(e -> e.organizationId().equals(organizationId))
                .forEach(e -> drop(e, status));
    }

    public int count(UUID organizationId) {
        return (int) entries.values().stream().filter(e -> e.organizationId().equals(organizationId)).count();
    }

    @Scheduled(fixedDelayString = "${app.realtime.sweep-interval:30s}")
    public void sweep() {
        Instant cutoff = clock.instant().minus(properties.idleTimeout());
        for (Entry entry : List.copyOf(entries.values())) {
            if (!entry.session().isOpen()) {
                forget(entry.session().getId());
            } else if (entry.lastSeen().get().isBefore(cutoff)) {
                drop(entry, IDLE_TIMEOUT);
            }
        }
    }

    private void send(Entry entry, String json) {
        try {
            if (!entry.session().isOpen()) {
                forget(entry.session().getId());
                return;
            }
            entry.session().sendMessage(new TextMessage(json));
        } catch (IOException | RuntimeException e) {
            log.warn("Dropping realtime session {}: send failed ({})", entry.session().getId(),
                    e.getClass().getSimpleName());
            drop(entry, CloseStatus.SERVER_ERROR);
        }
    }

    private void drop(Entry entry, CloseStatus status) {
        forget(entry.session().getId());
        try {
            entry.session().close(status);
        } catch (IOException | RuntimeException e) {
            log.debug("Realtime session {} was already closed", entry.session().getId());
        }
    }
}
