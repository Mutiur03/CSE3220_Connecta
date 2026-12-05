package com.connecta.backend.meta.service.webhook;

import com.connecta.backend.inbox.service.inbound.IncomingMessageService;
import com.connecta.backend.inbox.service.inbound.MessageChangeService;
import com.connecta.backend.inbox.service.inbound.MessageStatusService;
import com.connecta.backend.meta.domain.ConnectedChannelAccount;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.domain.MetaProcessedMessage;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.repository.MetaConnectedAccountRepository;
import com.connecta.backend.meta.repository.MetaConnectedPageRepository;
import com.connecta.backend.meta.repository.MetaProcessedMessageRepository;
import com.connecta.backend.org.domain.Organization;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

@Service
@RequiredArgsConstructor
public class WebhookEventProcessor {
    private static final String INSTAGRAM_PLATFORM = MetaConnectedAccount.PLATFORM_INSTAGRAM;

    private final MetaConnectedPageRepository pages;
    private final MetaConnectedAccountRepository accounts;
    private final MetaProcessedMessageRepository processed;
    private final MessagingEventParser parser;
    private final IncomingMessageService inbox;
    private final MessageChangeService changes;
    private final MessageStatusService statuses;
    private final ViewOnceService viewOnce;
    private final Clock clock;

    @Transactional
    public void processEntry(WebhookObject object, JsonNode entry) {
        List<NormalizedMessage> messages = parser.parse(object, entry);
        messages.forEach(viewOnce::recordIfEcho);
        List<ConnectedChannelAccount> targets = accountsFor(object, entry.path("id").asText(""));
        if (targets.isEmpty()) {
            return;
        }
        targets.forEach(account -> account.markWebhookReceived(clock.instant()));
        for (NormalizedMessage message : messages) {
            NormalizedMessage toStore = viewOnce.forStorage(message);
            targets.forEach(account -> deliver(account, toStore));
            targets.forEach(account -> viewOnce.hideStoredPhoto(account.getOrganization().getId(), message));
        }
        for (MessageChange change : parser.parseChanges(object, entry)) {
            targets.forEach(account -> changes.apply(account.getOrganization().getId(), change));
        }
        for (StatusReceipt receipt : parser.parseReceipts(object, entry)) {
            targets.forEach(account -> statuses.apply(account.getOrganization().getId(), receipt));
        }
    }

    private List<ConnectedChannelAccount> accountsFor(WebhookObject object, String entryId) {
        if (entryId.isBlank()) {
            return List.of();
        }
        if (object == WebhookObject.PAGE) {
            return List.copyOf(pages.findAllByPageId(entryId));
        }
        return List.copyOf(accounts.findAllByPlatformAndExternalAccountId(INSTAGRAM_PLATFORM, entryId));
    }

    private void deliver(ConnectedChannelAccount account, NormalizedMessage message) {
        Organization organization = account.getOrganization();
        if (processed.existsByOrganizationIdAndObjectAndExternalMessageId(organization.getId(), message.channel(),
                message.externalMessageId())) {
            return;
        }
        processed.save(new MetaProcessedMessage(organization, message.channel(), message.externalMessageId(),
                clock.instant()));
        inbox.receive(account, message);
    }
}
