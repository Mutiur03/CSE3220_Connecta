package com.connecta.backend.inbox.domain;

import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.org.domain.Membership;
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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "conversations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Conversation {
    public static final int EXTERNAL_THREAD_ID_MAX_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false, updatable = false)
    private Organization organization;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16, updatable = false)
    private Channel channel;

    @Column(name = "external_thread_id", nullable = false, length = EXTERNAL_THREAD_ID_MAX_LENGTH,
            updatable = false)
    private String externalThreadId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ConversationStatus status = ConversationStatus.OPEN;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "meta_page_id")
    private MetaConnectedPage metaPage;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "instagram_account_id")
    private MetaConnectedAccount instagramAccount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignee_membership_id")
    private Membership assignee;

    @Column(nullable = false)
    private boolean unread;

    @Column(name = "closed_at")
    private Instant closedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "closed_by_user_id")
    private User closedBy;

    @Column(name = "last_message_at")
    private Instant lastMessageAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Conversation(Organization organization, Channel channel, String externalThreadId) {
        this.organization = organization;
        this.channel = channel;
        this.externalThreadId = externalThreadId;
    }

    public void linkToPage(MetaConnectedPage page) {
        this.metaPage = page;
    }

    public void linkToInstagramAccount(MetaConnectedAccount account) {
        this.instagramAccount = account;
    }

    public void recordMessageAt(Instant sentAt) {
        if (lastMessageAt == null || sentAt.isAfter(lastMessageAt)) {
            lastMessageAt = sentAt;
        }
    }

    public ConversationAssignment assignTo(Membership newAssignee, User assignedBy, AssignmentSource source) {
        ConversationAssignment record = new ConversationAssignment(this, assignee, newAssignee, assignedBy, source);
        this.assignee = newAssignee;
        return record;
    }

    public void changeStatus(ConversationStatus newStatus, User changedBy, Instant changedAt) {
        if (newStatus == ConversationStatus.CLOSED && status != ConversationStatus.CLOSED) {
            closedAt = changedAt;
            closedBy = changedBy;
        } else if (newStatus != ConversationStatus.CLOSED) {
            closedAt = null;
            closedBy = null;
        }
        this.status = newStatus;
    }

    public void markUnread() {
        this.unread = true;
    }

    public void markRead() {
        this.unread = false;
    }

    public void changeReadState(boolean unread) {
        this.unread = unread;
    }

    @PrePersist
    void onCreate() {
        createdAt = updatedAt = Instant.now();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof Conversation other && getId() != null && getId().equals(other.getId());
    }

    @Override
    public int hashCode() {
        return Conversation.class.hashCode();
    }
}
