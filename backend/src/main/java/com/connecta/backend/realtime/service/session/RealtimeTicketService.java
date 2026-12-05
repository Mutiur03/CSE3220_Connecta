package com.connecta.backend.realtime.service.session;

import com.connecta.backend.config.RealtimeProperties;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.TenantAccessService;
import com.connecta.backend.realtime.dto.TicketResponse;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class RealtimeTicketService {
    private static final int TICKET_BYTES = 32;

    private static final class UserTickets {
        final Set<String> outstanding = new HashSet<>();
        final Deque<Instant> issued = new ArrayDeque<>();
    }

    private final TenantAccessService tenants;
    private final ActiveCaller activeCaller;
    private final RealtimeProperties properties;
    private final Clock clock;

    private final SecureRandom random = new SecureRandom();
    private final ConcurrentMap<String, RealtimeGrant> grants = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, UserTickets> perUser = new ConcurrentHashMap<>();

    public TicketResponse issue(String subject, UUID organizationId) {
        return issue(subject, null, organizationId);
    }

    public TicketResponse issue(String subject, UUID sessionId, UUID organizationId) {
        UUID userId = activeCaller.load(subject).getId();
        tenants.requireMembership(organizationId, userId);
        Instant now = clock.instant();
        String ticket = newTicket();
        perUser.compute(userId, (id, state) -> {
            UserTickets tickets = state == null ? new UserTickets() : state;
            prune(tickets, now);
            if (tickets.outstanding.size() >= properties.maxOutstandingTickets()
                    || tickets.issued.size() >= properties.maxTicketsPerWindow()) {
                throw new TooManyTicketsException();
            }
            grants.put(ticket, new RealtimeGrant(organizationId, userId, now.plus(properties.ticketTtl()), sessionId));
            tickets.outstanding.add(ticket);
            tickets.issued.addLast(now);
            return tickets;
        });
        return new TicketResponse(ticket, properties.ticketTtl().toSeconds());
    }

    public Optional<RealtimeGrant> redeem(String ticket) {
        if (ticket == null) {
            return Optional.empty();
        }
        Optional<RealtimeGrant> grant = Optional.ofNullable(grants.remove(ticket));
        grant.ifPresent(g -> perUser.computeIfPresent(g.userId(), (id, state) -> {
            state.outstanding.remove(ticket);
            return state;
        }));
        return grant.filter(g -> g.expiresAt().isAfter(clock.instant()));
    }

    @Scheduled(fixedDelayString = "${app.realtime.sweep-interval:30s}")
    public void sweepExpired() {
        Instant now = clock.instant();
        grants.values().removeIf(grant -> !grant.expiresAt().isAfter(now));
        for (UUID userId : perUser.keySet()) {
            perUser.computeIfPresent(userId, (id, state) -> {
                prune(state, now);
                return state.outstanding.isEmpty() && state.issued.isEmpty() ? null : state;
            });
        }
    }

    private void prune(UserTickets state, Instant now) {
        state.outstanding.removeIf(ticket -> {
            RealtimeGrant grant = grants.get(ticket);
            return grant == null || !grant.expiresAt().isAfter(now);
        });
        Instant windowStart = now.minus(properties.ticketRateWindow());
        while (!state.issued.isEmpty() && !state.issued.peekFirst().isAfter(windowStart)) {
            state.issued.removeFirst();
        }
    }

    private String newTicket() {
        byte[] bytes = new byte[TICKET_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
