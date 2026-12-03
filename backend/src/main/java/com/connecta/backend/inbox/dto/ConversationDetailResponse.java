package com.connecta.backend.inbox.dto;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.ChannelHealth;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ConversationParticipant;
import com.connecta.backend.inbox.domain.ConversationStatus;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One conversation with its customers and its assignee (null when unassigned), as the API returns it. Never exposes
 * the entity itself. {@code replyEligibility} says whether a reply is allowed now and how; {@code replyWindowEndsAt}
 * is when that window ends (null when no reply is allowed).
 * {@code channelHealth} says whether the connection behind the conversation needs attention.
 */
public record ConversationDetailResponse(
        UUID id,
        UUID organizationId,
        Channel channel,
        ConversationStatus status,
        boolean unread,
        List<ParticipantResponse> participants,
        ConversationAssignmentResponse.Person assignee,
        Instant lastMessageAt,
        Instant createdAt,
        Instant updatedAt,
        ReplyEligibility replyEligibility,
        Instant replyWindowEndsAt,
        ChannelHealth channelHealth) {

    public static ConversationDetailResponse from(Conversation conversation, List<ConversationParticipant> links,
            ReplyEligibility replyEligibility, Instant replyWindowEndsAt,
        ChannelHealth channelHealth) {
        return new ConversationDetailResponse(
                conversation.getId(),
                conversation.getOrganization().getId(),
                conversation.getChannel(),
                conversation.getStatus(),
                conversation.isUnread(),
                links.stream().map(link -> ParticipantResponse.from(link.getParticipant())).toList(),
                ConversationAssignmentResponse.Person.of(conversation.getAssignee()),
                conversation.getLastMessageAt(),
                conversation.getCreatedAt(),
                conversation.getUpdatedAt(),
                replyEligibility,
                replyWindowEndsAt,
                channelHealth);
    }
}
