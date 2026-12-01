package com.connecta.backend.inbox.repository;

import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.MessageStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageRepository extends JpaRepository<Message, UUID> {

    /** Whether this organization already stored the provider message. Scoped by organization. */
    boolean existsByOrganizationIdAndExternalMessageId(UUID organizationId, String externalMessageId);

    /** The provider message, scoped by organization. */
    @EntityGraph(attributePaths = {"senderParticipant", "sentByUser"})
    Optional<Message> findByOrganizationIdAndExternalMessageId(UUID organizationId, String externalMessageId);

    /** Messages of one direction sent at exactly this instant, scoped by organization. */
    List<Message> findByOrganizationIdAndDirectionAndSentAt(UUID organizationId, MessageDirection direction,
            Instant sentAt);

    /** One page of a conversation's messages, with sender and agent loaded in the same query. */
    @EntityGraph(attributePaths = {"senderParticipant", "sentByUser"})
    Page<Message> findByConversationIdAndOrganizationId(UUID conversationId, UUID organizationId, Pageable pageable);

    /** One message with its sender loaded, scoped by organization. */
    @EntityGraph(attributePaths = {"senderParticipant", "sentByUser"})
    Optional<Message> findByIdAndOrganizationId(UUID id, UUID organizationId);

    /** When the latest message of one direction in a conversation was sent, scoped by organization. */
    @Query("""
            select max(m.sentAt) from Message m
            where m.organization.id = :organizationId and m.conversation.id = :conversationId
              and m.direction = :direction""")
    Optional<Instant> findLatestSentAt(@Param("organizationId") UUID organizationId,
            @Param("conversationId") UUID conversationId, @Param("direction") MessageDirection direction);

    /** The oldest message of a conversation in this status with this exact body, sent in the range. */
    Optional<Message> findFirstByOrganizationIdAndConversationIdAndStatusAndBodyAndSentAtBetweenOrderBySentAtAsc(
            UUID organizationId, UUID conversationId, MessageStatus status, String body, Instant from, Instant to);

    /** The oldest outbound message with no agent (a webhook echo) and this exact body, sent in the range. */
    Optional<Message>
            findFirstByOrganizationIdAndConversationIdAndDirectionAndSentByUserIsNullAndBodyAndSentAtBetweenOrderBySentAtAsc(
            UUID organizationId, UUID conversationId, MessageDirection direction, String body, Instant from,
            Instant to);

    /**
     * Moves a conversation's outbound messages sent up to {@code until} from one of {@code from} to {@code target}
     * in one statement. Scoped by organization; the status guard keeps it forward-only.
     *
     * @return how many messages changed
     */
    @Modifying(flushAutomatically = true)
    @Query("""
            update Message m set m.status = :target
            where m.organization.id = :organizationId and m.conversation.id = :conversationId
              and m.direction = com.connecta.backend.inbox.domain.MessageDirection.OUTBOUND
              and m.status in :from and m.sentAt <= :until""")
    int advanceOutbound(@Param("organizationId") UUID organizationId, @Param("conversationId") UUID conversationId,
            @Param("from") Collection<MessageStatus> from, @Param("target") MessageStatus target,
            @Param("until") Instant until);
}
