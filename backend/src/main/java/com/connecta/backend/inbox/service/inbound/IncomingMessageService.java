package com.connecta.backend.inbox.service.inbound;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ConversationParticipant;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.Participant;
import com.connecta.backend.inbox.repository.ConversationParticipantRepository;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageAttachmentRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.inbox.repository.ParticipantRepository;
import com.connecta.backend.inbox.service.outbound.OutgoingMessageRecorder;
import com.connecta.backend.meta.domain.ConnectedChannelAccount;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.service.webhook.NormalizedMessage;
import com.connecta.backend.org.domain.Organization;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class IncomingMessageService {
    private final ParticipantRepository participants;
    private final ConversationRepository conversations;
    private final ConversationParticipantRepository links;
    private final MessageRepository messages;
    private final MessageAttachmentRepository attachments;
    private final MessageReconciler reconciler;
    private final ApplicationEventPublisher publisher;

    @Transactional
    public void receive(ConnectedChannelAccount account, NormalizedMessage incoming) {
        if (messages.existsByOrganizationIdAndExternalMessageId(account.getOrganization().getId(),
                incoming.externalMessageId())) {
            log.debug("Skipping a message the organization already has");
            return;
        }
        insert(account, incoming, true);
    }

    @Transactional
    public HistoryMessageOutcome importHistorical(ConnectedChannelAccount account, NormalizedMessage incoming) {
        Optional<Message> stored = messages.findByOrganizationIdAndExternalMessageId(
                account.getOrganization().getId(), incoming.externalMessageId());
        if (stored.isPresent()) {
            return reconciler.reconcile(stored.get(), incoming) ? HistoryMessageOutcome.UPDATED
                    : HistoryMessageOutcome.UNCHANGED;
        }
        insert(account, incoming, false);
        return HistoryMessageOutcome.INSERTED;
    }

    private void insert(ConnectedChannelAccount account, NormalizedMessage incoming, boolean announce) {
        Organization organization = account.getOrganization();
        Channel channel = channelOf(incoming.channel());
        Participant customer = participantFor(organization, channel, incoming.peerId());
        Optional<Conversation> existing = conversations.findByOrganizationIdAndChannelAndExternalThreadId(
                organization.getId(), channel, incoming.peerId());
        Conversation conversation = existing
                .orElseGet(() -> startConversation(organization, account, channel, customer, incoming.peerId()));
        Optional<Message> pending = existing.flatMap(found -> pendingSendOf(found, incoming));
        Message saved;
        if (pending.isPresent()) {
            saved = pending.get();
            saved.confirmSent(incoming.externalMessageId());
            log.info("Meta confirmed a send whose outcome was unknown");
        } else {
            saved = messages.save(toMessage(conversation, customer, incoming));
            saveAttachments(saved, incoming);
        }
        conversation.recordMessageAt(incoming.sentAt());
        if (announce) {
            if (saved.getDirection() == MessageDirection.INBOUND) {
                conversation.markUnread();
            }
            publisher.publishEvent(new MessageReceivedEvent(organization.getId(), conversation.getId(),
                    saved.getId(), channel, saved.getDirection(), existing.isEmpty()));
        }
    }

    private Optional<Message> pendingSendOf(Conversation conversation, NormalizedMessage incoming) {
        if (incoming.direction() != NormalizedMessage.Direction.OUTBOUND) {
            return Optional.empty();
        }
        return messages.findFirstByOrganizationIdAndConversationIdAndStatusInAndBodyAndSentAtBetweenOrderBySentAtAsc(
                conversation.getOrganization().getId(), conversation.getId(), Message.AWAITING_CONFIRMATION,
                incoming.text(),
                incoming.sentAt().minus(OutgoingMessageRecorder.ECHO_MATCH_WINDOW),
                incoming.sentAt().plus(OutgoingMessageRecorder.ECHO_MATCH_WINDOW));
    }

    static Channel channelOf(WebhookObject object) {
        return switch (object) {
            case PAGE -> Channel.MESSENGER;
            case INSTAGRAM -> Channel.INSTAGRAM;
        };
    }

    private Participant participantFor(Organization organization, Channel channel, String externalId) {
        return participants.findByOrganizationIdAndChannelAndExternalId(organization.getId(), channel, externalId)
                .orElseGet(() -> participants.save(new Participant(organization, channel, externalId, null)));
    }

    private Conversation startConversation(Organization organization, ConnectedChannelAccount account,
            Channel channel, Participant customer,
            String threadId) {
        Conversation created = new Conversation(organization, channel, threadId);
        account.linkTo(created);
        Conversation conversation = conversations.save(created);
        links.save(new ConversationParticipant(conversation, customer));
        return conversation;
    }

    private void saveAttachments(Message message, NormalizedMessage incoming) {
        if (!incoming.attachments().isEmpty()) {
            attachments.saveAll(incoming.attachments().stream().map(file -> MessageAttachment.fromProvider(message,
                    file.kind(), file.url(), file.fileName(), file.contentType())).toList());
        }
    }

    private static Message toMessage(Conversation conversation, Participant customer, NormalizedMessage incoming) {
        return switch (incoming.direction()) {
            case INBOUND -> Message.inbound(conversation, customer, incoming.externalMessageId(), incoming.text(),
                    incoming.sentAt());
            case OUTBOUND -> Message.outbound(conversation, null, incoming.externalMessageId(), incoming.text(),
                    incoming.sentAt());
        };
    }
}
