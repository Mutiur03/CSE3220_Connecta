package com.connecta.backend.meta.service.profile;

import com.connecta.backend.config.ProfileLookupConfig;
import com.connecta.backend.config.ProfileLookupProperties;
import com.connecta.backend.inbox.service.inbound.HistoryImportedEvent;
import com.connecta.backend.inbox.service.inbound.MessageReceivedEvent;
import com.connecta.backend.inbox.service.conversation.ParticipantProfileService;
import com.connecta.backend.inbox.service.conversation.ProfileTarget;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class CustomerProfileListener {
    private final ParticipantProfileService profiles;
    private final CustomerProfileClientFactory clients;
    private final ProfileLookupProperties lookup;

    @Async(ProfileLookupConfig.EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMessageReceived(MessageReceivedEvent event) {
        try {
            profiles.findNeedingRefresh(event.organizationId(), event.conversationId()).ifPresent(this::refresh);
        } catch (RuntimeException e) {
            log.warn("Customer profile lookup failed for conversation {}: {}", event.conversationId(),
                    e.getClass().getSimpleName());
        }
    }

    @Async(ProfileLookupConfig.EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onHistoryImported(HistoryImportedEvent event) {
        try {
            profiles.findNeverLookedUp(event.organizationId(), lookup.importRefreshLimit())
                    .forEach(this::refreshQuietly);
        } catch (RuntimeException e) {
            log.warn("Customer profile refresh after import failed: {}", e.getClass().getSimpleName());
        }
    }

    @Async(ProfileLookupConfig.EXECUTOR)
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            profiles.findNeverLookedUp(lookup.importRefreshLimit()).forEach(this::refreshQuietly);
        } catch (RuntimeException e) {
            log.warn("Customer profile catch-up failed: {}", e.getClass().getSimpleName());
        }
    }

    private void refreshQuietly(ProfileTarget customer) {
        try {
            refresh(customer);
        } catch (RuntimeException e) {
            log.warn("Customer profile lookup failed for conversation {}: {}", customer.conversationId(),
                    e.getClass().getSimpleName());
        }
    }

    private void refresh(ProfileTarget customer) {
        clients.forChannel(customer.channel()).fetchProfile(customer)
                .ifPresent(profile -> profiles.storeProfile(customer, profile.name(), profile.pictureUrl()));
    }
}
