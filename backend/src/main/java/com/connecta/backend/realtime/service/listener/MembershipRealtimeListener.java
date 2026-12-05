package com.connecta.backend.realtime.service.listener;

import com.connecta.backend.org.service.member.MemberRemovedEvent;
import com.connecta.backend.realtime.service.session.RealtimeSessionRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
@Slf4j
public class MembershipRealtimeListener {
    private final RealtimeSessionRegistry registry;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onMemberRemoved(MemberRemovedEvent event) {
        try {
            registry.closeSessions(event.organizationId(), event.userId(), RealtimeSessionRegistry.ACCESS_REVOKED);
        } catch (RuntimeException e) {
            log.warn("Closing realtime sessions failed for organization {}", event.organizationId(), e);
        }
    }
}
