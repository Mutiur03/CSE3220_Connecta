package com.connecta.backend.inbox.repository;

import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.domain.MessageStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageRepository extends JpaRepository<Message, UUID> {
    boolean existsByOrganizationIdAndExternalMessageId(UUID organizationId, String externalMessageId);

    @EntityGraph(attributePaths = {"senderParticipant", "sentByUser"})
    Optional<Message> findByOrganizationIdAndExternalMessageId(UUID organizationId, String externalMessageId);

    @EntityGraph(attributePaths = {"conversation", "sentByUser"})
    Optional<Message> findByOrganizationIdAndClientMessageId(UUID organizationId, String clientMessageId);

    List<Message> findByOrganizationIdAndDirectionAndSentAt(UUID organizationId, MessageDirection direction,
            Instant sentAt);

    @EntityGraph(attributePaths = {"senderParticipant", "sentByUser"})
    Page<Message> findByConversationIdAndOrganizationId(UUID conversationId, UUID organizationId, Pageable pageable);

    @EntityGraph(attributePaths = {"senderParticipant", "sentByUser"})
    Optional<Message> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Query("""
            select max(m.sentAt) from Message m
            where m.organization.id = :organizationId and m.conversation.id = :conversationId
              and m.direction = :direction""")
    Optional<Instant> findLatestSentAt(@Param("organizationId") UUID organizationId,
            @Param("conversationId") UUID conversationId, @Param("direction") MessageDirection direction);

    Optional<Message> findFirstByOrganizationIdAndConversationIdAndStatusInAndBodyAndSentAtBetweenOrderBySentAtAsc(
            UUID organizationId, UUID conversationId, Collection<MessageStatus> statuses, String body, Instant from,
            Instant to);

    Optional<Message>
            findFirstByOrganizationIdAndConversationIdAndDirectionAndSentByUserIsNullAndBodyAndSentAtBetweenOrderBySentAtAsc(
            UUID organizationId, UUID conversationId, MessageDirection direction, String body, Instant from,
            Instant to);

    @Modifying(flushAutomatically = true)
    @Query("""
            update Message m set m.status = :target
            where m.organization.id = :organizationId and m.conversation.id = :conversationId
              and m.direction = com.connecta.backend.inbox.domain.MessageDirection.OUTBOUND
              and m.status in :from and m.sentAt <= :until""")
    int advanceOutbound(@Param("organizationId") UUID organizationId, @Param("conversationId") UUID conversationId,
            @Param("from") Collection<MessageStatus> from, @Param("target") MessageStatus target,
            @Param("until") Instant until);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE messages m SET status = 'SENDING', attempts = m.attempts + 1, last_attempt_at = :now,
                   next_attempt_at = NULL
            WHERE m.id = :id AND m.status = 'QUEUED' AND m.next_attempt_at <= :now
              AND NOT EXISTS (SELECT 1 FROM messages e
                              WHERE e.conversation_id = m.conversation_id AND e.status IN ('QUEUED', 'SENDING')
                                AND (e.sent_at, e.id) < (m.sent_at, m.id))""", nativeQuery = true)
    int claimQueued(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Message m set m.status = com.connecta.backend.inbox.domain.MessageStatus.SENT,
                   m.externalMessageId = :externalId
            where m.id = :id and m.status = com.connecta.backend.inbox.domain.MessageStatus.SENDING""")
    int markSent(@Param("id") UUID id, @Param("externalId") String externalId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Message m set m.status = com.connecta.backend.inbox.domain.MessageStatus.QUEUED,
                   m.nextAttemptAt = :dueAt
            where m.id = :id and m.status = com.connecta.backend.inbox.domain.MessageStatus.SENDING""")
    int requeue(@Param("id") UUID id, @Param("dueAt") Instant dueAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Message m set m.status = com.connecta.backend.inbox.domain.MessageStatus.FAILED,
                   m.failureReason = :reason
            where m.id = :id and m.status = com.connecta.backend.inbox.domain.MessageStatus.SENDING""")
    int markFailed(@Param("id") UUID id, @Param("reason") MessageFailureReason reason);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Message m set m.status = com.connecta.backend.inbox.domain.MessageStatus.UNCERTAIN
            where m.id = :id and m.status = com.connecta.backend.inbox.domain.MessageStatus.SENDING""")
    int markUncertain(@Param("id") UUID id);

    long countByStatus(MessageStatus status);

    @Query("""
            select count(m) from Message m
            where m.status = com.connecta.backend.inbox.domain.MessageStatus.QUEUED
              and m.nextAttemptAt > current_timestamp""")
    long countRetryWaiting();

    @Query("""
            select min(m.sentAt) from Message m
            where m.status = com.connecta.backend.inbox.domain.MessageStatus.QUEUED""")
    Instant oldestQueuedSentAt();

    @Query(value = """
            SELECT m.* FROM messages m
            WHERE m.status = 'QUEUED' AND m.next_attempt_at <= :dueBefore
              AND NOT EXISTS (SELECT 1 FROM messages e
                              WHERE e.conversation_id = m.conversation_id AND e.status IN ('QUEUED', 'SENDING')
                                AND (e.sent_at, e.id) < (m.sent_at, m.id))
            ORDER BY m.sent_at, m.id
            LIMIT :limit""", nativeQuery = true)
    List<Message> findStaleQueued(@Param("dueBefore") Instant dueBefore, @Param("limit") int limit);

    Optional<Message> findFirstByConversationIdAndStatusInOrderBySentAtAscIdAsc(UUID conversationId,
            Collection<MessageStatus> statuses);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Message m set m.nextAttemptAt = :now
            where m.id in :ids and m.status = com.connecta.backend.inbox.domain.MessageStatus.QUEUED
              and m.nextAttemptAt < :now""")
    int touchQueued(@Param("ids") Collection<UUID> ids, @Param("now") Instant now);

    @Query("""
            select m from Message m
            where m.status = com.connecta.backend.inbox.domain.MessageStatus.SENDING and m.lastAttemptAt <= :claimedBefore
            order by m.lastAttemptAt""")
    List<Message> findStuckSending(@Param("claimedBefore") Instant claimedBefore, Limit limit);
}
