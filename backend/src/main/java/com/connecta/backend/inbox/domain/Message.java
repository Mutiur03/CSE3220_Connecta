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
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * One message in a conversation. An inbound message names the customer who sent it, an outbound one the
 * agent (user) who sent it. The Meta message id is unique per organization, so a duplicate webhook event
 * cannot create a second row. An outbound message carries a {@link MessageStatus} that only moves forward; a
 * FAILED one names its {@link MessageFailureReason}. A FAILED or PENDING message has no Meta id: Meta refused it,
 * or did not confirm it yet ({@link #confirmSent} attaches the id later).
 */
@Entity
@Table(name = "messages")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Message {

    public static final int EXTERNAL_MESSAGE_ID_MAX_LENGTH = 255;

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

    /** Set once, by the constructor or by {@link #confirmSent}; null only while PENDING or FAILED. */
    @Column(name = "external_message_id", length = EXTERNAL_MESSAGE_ID_MAX_LENGTH)
    private String externalMessageId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private MessageStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_reason", length = 32, updatable = false)
    private MessageFailureReason failureReason;

    /** The only column a history reconcile may change, through {@link #correctBody}. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;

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

    /** A send Meta did not confirm (PENDING): it may still arrive, so the echo or the sync confirms it. */
    public static Message pendingOutbound(Conversation conversation, User sentBy, String body, Instant sentAt) {
        return new Message(conversation, MessageDirection.OUTBOUND, null, sentBy, null, body, sentAt,
                MessageStatus.PENDING, null);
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
     * Confirms a PENDING message with the Meta id its echo or the sync reported: it becomes SENT.
     *
     * @return true when the message was PENDING and is now SENT
     */
    public boolean confirmSent(String metaMessageId) {
        if (status != MessageStatus.PENDING || !advanceTo(MessageStatus.SENT)) {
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
