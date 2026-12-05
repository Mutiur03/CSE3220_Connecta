package com.connecta.backend.inbox.domain;

import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.user.domain.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * One message in a conversation. An inbound message names the customer who sent it, an outbound one the
 * agent (user) who sent it. The Meta message id is unique per organization, so a duplicate webhook event
 * cannot create a second row. An outbound message carries a {@link MessageStatus} that only moves forward; a
 * FAILED one names its {@link MessageFailureReason}. Until Meta accepts it a reply has no Meta id: it is QUEUED,
 * SENDING or UNCERTAIN ({@link #confirmSent} attaches the id when Meta's echo arrives), or FAILED. The queue's
 * own transitions are atomic updates in {@code MessageRepository}; {@code attempts}, {@code nextAttemptAt} and
 * {@code lastAttemptAt} belong to them.
 */
@Entity
@Table(name = "messages")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Message {

    public static final int EXTERNAL_MESSAGE_ID_MAX_LENGTH = 255;

    /** The statuses whose Meta delivery is not known yet: the echo or the sync decides. */
    public static final Set<MessageStatus> AWAITING_CONFIRMATION = EnumSet.of(MessageStatus.SENDING,
            MessageStatus.UNCERTAIN);

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false, updatable = false)
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false, updatable = false)
    private Conversation conversation;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16, updatable = false)
    private MessageDirection direction;

    /** Set for inbound messages. Null once the customer's participant row is removed. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sender_participant_id", updatable = false)
    private Participant senderParticipant;

    /** Set for outbound messages. Null once the agent's user is deleted. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sent_by_user_id")
    private User sentByUser;

    /** Set once, by the constructor or by {@link #confirmSent}; null until SENT. */
    @Column(name = "external_message_id", length = EXTERNAL_MESSAGE_ID_MAX_LENGTH)
    private String externalMessageId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private MessageStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_reason", length = 32)
    private MessageFailureReason failureReason;

    /** The only column a history reconcile may change, through {@link #correctBody}. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;

    /** How many times the outbound queue claimed this reply for a Meta call. */
    @Column(nullable = false)
    private int attempts;

    /** When a QUEUED reply may be claimed (a retry waits here); null once it left the queue. */
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    /** The id the sender gave this reply, unique per organization; null for every message that did not come from a send. */
    @Column(name = "client_message_id", length = 64, updatable = false)
    private String clientMessageId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private Message(Conversation conversation, MessageDirection direction, Participant senderParticipant,
            User sentByUser, String externalMessageId, String body, Instant sentAt, MessageStatus status,
            MessageFailureReason failureReason) {
        this.organization = conversation.getOrganization();
        this.conversation = conversation;
        this.direction = direction;
        this.senderParticipant = senderParticipant;
        this.sentByUser = sentByUser;
        this.externalMessageId = externalMessageId;
        this.body = body;
        this.sentAt = sentAt;
        this.status = status;
        this.failureReason = failureReason;
    }

    public static Message inbound(Conversation conversation, Participant sender, String externalMessageId,
            String body, Instant sentAt) {
        return new Message(conversation, MessageDirection.INBOUND, sender, null, externalMessageId, body, sentAt,
                MessageStatus.SENT, null);
    }

    /** A message Meta accepted (SENT). */
    public static Message outbound(Conversation conversation, User sentBy, String externalMessageId,
            String body, Instant sentAt) {
        return new Message(conversation, MessageDirection.OUTBOUND, null, sentBy, externalMessageId, body, sentAt,
                MessageStatus.SENT, null);
    }

    /** A reply waiting for the outbound queue (QUEUED), due at once. */
    public static Message queuedOutbound(Conversation conversation, User sentBy, String body, Instant queuedAt) {
        return queuedOutbound(conversation, sentBy, body, queuedAt, null);
    }

    /** The same, named by the sender's own id so a repeat of the send finds this row ({@code clientMessageId} may be null). */
    public static Message queuedOutbound(Conversation conversation, User sentBy, String body, Instant queuedAt,
            String clientMessageId) {
        Message message = new Message(conversation, MessageDirection.OUTBOUND, null, sentBy, null, body, queuedAt,
                MessageStatus.QUEUED, null);
        message.nextAttemptAt = queuedAt;
        message.clientMessageId = clientMessageId;
        return message;
    }

    /** A send Meta refused (FAILED, terminal). */
    public static Message failedOutbound(Conversation conversation, User sentBy, String body, Instant sentAt,
            MessageFailureReason reason) {
        return new Message(conversation, MessageDirection.OUTBOUND, null, sentBy, null, body, sentAt,
                MessageStatus.FAILED, reason);
    }

    /**
     * Moves the status forward (see {@link MessageStatus#canMoveTo}); a backwards or repeated move is ignored.
     *
     * @return true when the status changed
     */
    public boolean advanceTo(MessageStatus next) {
        if (direction != MessageDirection.OUTBOUND || !status.canMoveTo(next)) {
            return false;
        }
        this.status = next;
        return true;
    }

    /**
     * Confirms a SENDING or UNCERTAIN message with the Meta id its echo or the sync reported: it becomes SENT.
     *
     * @return true when the message was waiting for Meta's confirmation and is now SENT
     */
    public boolean confirmSent(String metaMessageId) {
        if (!AWAITING_CONFIRMATION.contains(status) || !advanceTo(MessageStatus.SENT)) {
            return false;
        }
        this.externalMessageId = metaMessageId;
        return true;
    }

    /**
     * Names the agent on an outbound message the webhook echo stored before the send finished.
     *
     * @return true when the sender changed, false when the message already had one or is inbound
     */
    public boolean attributeTo(User agent) {
        if (direction == MessageDirection.OUTBOUND && sentByUser == null) {
            this.sentByUser = agent;
            return true;
        }
        return false;
    }

    /**
     * Replaces the body with the text Meta now returns for this message (for example the label {@code [Attachment]}
     * becomes {@code [Photo]} once the media is known). Nothing else about the message changes.
     *
     * @return true when the body changed, false when the text is null or already equal
     */
    public boolean correctBody(String providerText) {
        if (providerText == null || providerText.equals(body)) {
            return false;
        }
        this.body = providerText;
        return true;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof Message other && getId() != null && getId().equals(other.getId());
    }

    @Override
    public int hashCode() {
        return Message.class.hashCode();
    }
}
