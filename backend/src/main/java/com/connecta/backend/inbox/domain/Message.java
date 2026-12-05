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

@Entity
@Table(name = "messages")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Message {
    public static final int EXTERNAL_MESSAGE_ID_MAX_LENGTH = 255;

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

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sender_participant_id", updatable = false)
    private Participant senderParticipant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sent_by_user_id")
    private User sentByUser;

    @Column(name = "external_message_id", length = EXTERNAL_MESSAGE_ID_MAX_LENGTH)
    private String externalMessageId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private MessageStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_reason", length = 32)
    private MessageFailureReason failureReason;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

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

    public static Message outbound(Conversation conversation, User sentBy, String externalMessageId,
            String body, Instant sentAt) {
        return new Message(conversation, MessageDirection.OUTBOUND, null, sentBy, externalMessageId, body, sentAt,
                MessageStatus.SENT, null);
    }

    public static Message queuedOutbound(Conversation conversation, User sentBy, String body, Instant queuedAt) {
        return queuedOutbound(conversation, sentBy, body, queuedAt, null);
    }

    public static Message queuedOutbound(Conversation conversation, User sentBy, String body, Instant queuedAt,
            String clientMessageId) {
        Message message = new Message(conversation, MessageDirection.OUTBOUND, null, sentBy, null, body, queuedAt,
                MessageStatus.QUEUED, null);
        message.nextAttemptAt = queuedAt;
        message.clientMessageId = clientMessageId;
        return message;
    }

    public static Message failedOutbound(Conversation conversation, User sentBy, String body, Instant sentAt,
            MessageFailureReason reason) {
        return new Message(conversation, MessageDirection.OUTBOUND, null, sentBy, null, body, sentAt,
                MessageStatus.FAILED, reason);
    }

    public boolean advanceTo(MessageStatus next) {
        if (direction != MessageDirection.OUTBOUND || !status.canMoveTo(next)) {
            return false;
        }
        this.status = next;
        return true;
    }

    public boolean confirmSent(String metaMessageId) {
        if (!AWAITING_CONFIRMATION.contains(status) || !advanceTo(MessageStatus.SENT)) {
            return false;
        }
        this.externalMessageId = metaMessageId;
        return true;
    }

    public boolean attributeTo(User agent) {
        if (direction == MessageDirection.OUTBOUND && sentByUser == null) {
            this.sentByUser = agent;
            return true;
        }
        return false;
    }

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
