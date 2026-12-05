package com.connecta.backend.inbox.service.conversation;

import com.connecta.backend.inbox.domain.ChannelHealth;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ConversationStatus;
import com.connecta.backend.inbox.dto.ConversationDetailResponse;
import com.connecta.backend.inbox.repository.ConversationParticipantRepository;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.service.outbound.MessagingEligibilityService;
import com.connecta.backend.inbox.service.outbound.ReplyWindow;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.TenantAccessService;
import com.connecta.backend.user.domain.User;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ConversationDetailService {
    private final ConversationRepository conversations;
    private final ConversationParticipantRepository participants;
    private final TenantAccessService tenants;
    private final ActiveCaller activeCaller;
    private final Clock clock;
    private final MessagingEligibilityService eligibility;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public ConversationDetailResponse get(String subject, UUID organizationId, UUID conversationId) {
        return detail(find(subject, organizationId, conversationId));
    }

    @Transactional
    public ConversationDetailResponse updateStatus(String subject, UUID organizationId, UUID conversationId,
            ConversationStatus status) {
        User caller = activeCaller.load(subject);
        Conversation conversation = find(caller, organizationId, conversationId);
        conversation.changeStatus(status, caller, clock.instant());
        ConversationDetailResponse result = detail(conversations.saveAndFlush(conversation));
        events.publishEvent(new ConversationUpdatedEvent(organizationId, conversationId));
        return result;
    }

    @Transactional
    public void updateReadState(String subject, UUID organizationId, UUID conversationId, boolean unread) {
        Conversation conversation = find(subject, organizationId, conversationId);
        conversation.changeReadState(unread);
        conversations.saveAndFlush(conversation);
        events.publishEvent(new ConversationUpdatedEvent(organizationId, conversationId));
    }

    @Transactional(readOnly = true)
    public Conversation find(String subject, UUID organizationId, UUID conversationId) {
        return find(activeCaller.load(subject), organizationId, conversationId);
    }

    private Conversation find(User caller, UUID organizationId, UUID conversationId) {
        tenants.requireMembership(organizationId, caller.getId());
        return conversations.findByIdAndOrganizationId(conversationId, organizationId)
                .orElseThrow(ConversationNotFoundException::new);
    }

    private ConversationDetailResponse detail(Conversation conversation) {
        ReplyWindow window = eligibility.evaluate(conversation);
        return ConversationDetailResponse.from(conversation, participants
                .findByConversationIdAndOrganizationId(conversation.getId(), conversation.getOrganization().getId()),
                window.eligibility(), window.endsAt(), channelHealth(conversation));
    }

    private static ChannelHealth channelHealth(Conversation conversation) {
        MetaConnectedPage page = conversation.getMetaPage();
        MetaConnectedAccount account = conversation.getInstagramAccount();
        if (page != null) {
            return health(page.getTokenInvalidAt(), page.getWebhookSubscriptionFailedAt());
        }
        if (account != null) {
            return health(account.getTokenInvalidAt(), account.getWebhookSubscriptionFailedAt());
        }
        return ChannelHealth.OK;
    }

    private static ChannelHealth health(Instant tokenInvalidAt, Instant subscriptionFailedAt) {
        if (tokenInvalidAt != null) {
            return ChannelHealth.RECONNECT_NEEDED;
        }
        return subscriptionFailedAt != null ? ChannelHealth.SUBSCRIPTION_FAILED : ChannelHealth.OK;
    }
}
