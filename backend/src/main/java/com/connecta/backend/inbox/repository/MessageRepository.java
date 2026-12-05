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

    /** Whether this organization already stored the provider message. Scoped by organization. */
    boolean existsByOrganizationIdAndExternalMessageId(UUID organizationId, String externalMessageId);

    /** The provider message, scoped by organization. */
    @EntityGraph(attributePaths = {"senderParticipant", "sentByUser"})
    Optional<Message> findByOrganizationIdAndExternalMessageId(UUID organizationId, String externalMessageId);

    /** The reply a sender already named with this client id, scoped by organization. */
    @EntityGraph(attributePaths = {"conversation", "sentByUser"})
    Optional<Message> findByOrganizationIdAndClientMessageId(UUID organizationId, String clientMessageId);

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

    /** The oldest message of a conversation in one of these statuses with this exact body, sent in the range. */
    Optional<Message> findFirstByOrganizationIdAndConversationIdAndStatusInAndBodyAndSentAtBetweenOrderBySentAtAsc(
            UUID organizationId, UUID conversationId, Collection<MessageStatus> statuses, String body, Instant from,
            Instant to);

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

    /**
     * The outbound queue's claim, one atomic statement: QUEUED to SENDING when the reply is due and no earlier reply
     * of its conversation is still QUEUED or SENDING (so replies leave in order, also after a retry). Zero rows
     * means another consumer took it, it is not due, it is not QUEUED, or an earlier reply goes first.
     *
     * @return 1 when this caller now owns the send, else 0
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE messages m SET status = 'SENDING', attempts = m.attempts + 1, last_attempt_at = :now,
                   next_attempt_at = NULL
            WHERE m.id = :id AND m.status = 'QUEUED' AND m.next_attempt_at <= :now
              AND NOT EXISTS (SELECT 1 FROM messages e
                              WHERE e.conversation_id = m.conversation_id AND e.status IN ('QUEUED', 'SENDING')
                                AND (e.sent_at, e.id) < (m.sent_at, m.id))""", nativeQuery = true)
    int claimQueued(@Param("id") UUID id, @Param("now") Instant now);

    /** SENDING to SENT with Meta's id. Zero rows when the echo confirmed it first. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Message m set m.status = com.connecta.backend.inbox.domain.MessageStatus.SENT,
                   m.externalMessageId = :externalId
            where m.id = :id and m.status = com.connecta.backend.inbox.domain.MessageStatus.SENDING""")
    int markSent(@Param("id") UUID id, @Param("externalId") String externalId);

    /** SENDING back to QUEUED, due again at {@code dueAt}: a certain failure that is worth another attempt. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Message m set m.status = com.connecta.backend.inbox.domain.MessageStatus.QUEUED,
                   m.nextAttemptAt = :dueAt
            where m.id = :id and m.status = com.connecta.backend.inbox.domain.MessageStatus.SENDING""")
    int requeue(@Param("id") UUID id, @Param("dueAt") Instant dueAt);

    /** SENDING to FAILED with the reason. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Message m set m.status = com.connecta.backend.inbox.domain.MessageStatus.FAILED,
                   m.failureReason = :reason
            where m.id = :id and m.status = com.connecta.backend.inbox.domain.MessageStatus.SENDING""")
    int markFailed(@Param("id") UUID id, @Param("reason") MessageFailureReason reason);

    /** SENDING to UNCERTAIN: the request may have reached Meta, so it is never sent again by the queue. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Message m set m.status = com.connecta.backend.inbox.domain.MessageStatus.UNCERTAIN
            where m.id = :id and m.status = com.connecta.backend.inbox.domain.MessageStatus.SENDING""")
    int markUncertain(@Param("id") UUID id);

    /** How many replies are in {@code status}; the queue's partial indexes keep this to the unsent rows. */
    long countByStatus(MessageStatus status);

    /** QUEUED replies that are not due yet: they wait for a retry (a due one is waiting for its turn instead). */
    @Query("""
            select count(m) from Message m
            where m.status = com.connecta.backend.inbox.domain.MessageStatus.QUEUED
              and m.nextAttemptAt > current_timestamp""")
    long countRetryWaiting();

    /** When the oldest QUEUED reply was written, or null when none is waiting. */
    @Query("""
            select min(m.sentAt) from Message m
            where m.status = com.connecta.backend.inbox.domain.MessageStatus.QUEUED""")
    Instant oldestQueuedSentAt();

    /**
     * The first unsent reply of each conversation, when it is QUEUED and due at or before {@code dueBefore}, oldest
     * first: the ones the broker may have lost. Only that reply can be sent (see {@link #claimQueued}), so a reply
     * behind a SENDING one, behind one that is not due yet, or behind any other is never listed: publishing it would
     * only make the consumer skip it. Which reply is first is decided before the due filter, as the claim does.
     */
    @Query(value = """
            SELECT m.* FROM messages m
            WHERE m.status = 'QUEUED' AND m.next_attempt_at <= :dueBefore
              AND NOT EXISTS (SELECT 1 FROM messages e
                              WHERE e.conversation_id = m.conversation_id AND e.status IN ('QUEUED', 'SENDING')
                                AND (e.sent_at, e.id) < (m.sent_at, m.id))
            ORDER BY m.sent_at, m.id
            LIMIT :limit""", nativeQuery = true)
    List<Message> findStaleQueued(@Param("dueBefore") Instant dueBefore, @Param("limit") int limit);

    /** The first unsent (QUEUED or SENDING) reply of the conversation, if any. */
    Optional<Message> findFirstByConversationIdAndStatusInOrderBySentAtAscIdAsc(UUID conversationId,
            Collection<MessageStatus> statuses);

    /** Marks QUEUED replies as just published, so the sweeper leaves them alone for another interval. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Message m set m.nextAttemptAt = :now
            where m.id in :ids and m.status = com.connecta.backend.inbox.domain.MessageStatus.QUEUED
              and m.nextAttemptAt < :now""")
    int touchQueued(@Param("ids") Collection<UUID> ids, @Param("now") Instant now);

    /** SENDING replies claimed at or before {@code claimedBefore}: a consumer that died or a lost result. */
    @Query("""
            select m from Message m
            where m.status = com.connecta.backend.inbox.domain.MessageStatus.SENDING and m.lastAttemptAt <= :claimedBefore
            order by m.lastAttemptAt""")
    List<Message> findStuckSending(@Param("claimedBefore") Instant claimedBefore, Limit limit);
}
