package com.connecta.backend.meta.domain;

import com.connecta.backend.inbox.domain.Conversation;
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
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "meta_connected_accounts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MetaConnectedAccount implements ConnectedChannelAccount {
    public static final String PLATFORM_INSTAGRAM = "INSTAGRAM";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false, updatable = false)
    private Organization organization;

    @Column(nullable = false, length = 16, updatable = false)
    private String platform;

    @Column(name = "external_account_id", nullable = false, length = 64, updatable = false)
    private String externalAccountId;

    @Column(length = 150)
    private String username;

    @Column(name = "access_token_encrypted", nullable = false, columnDefinition = "TEXT")
    private String accessTokenEncrypted;

    @Column(name = "token_expires_at")
    private Instant tokenExpiresAt;

    @Column(name = "token_invalid_at")
    private Instant tokenInvalidAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "granted_by_user_id")
    private User grantedBy;

    @Column(name = "history_imported_at")
    private Instant historyImportedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "history_import_error", length = 16)
    private HistoryImportFailure historyImportError;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @Column(name = "history_import_failed_at")
    private Instant historyImportFailedAt;

    @Column(name = "last_webhook_at")
    private Instant lastWebhookAt;

    @Column(name = "webhook_subscription_failed_at")
    private Instant webhookSubscriptionFailedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public MetaConnectedAccount(Organization organization, String platform, String externalAccountId) {
        this.organization = organization;
        this.platform = platform;
        this.externalAccountId = externalAccountId;
    }

    public void refresh(String username, String accessTokenEncrypted, Instant tokenExpiresAt, User grantedBy,
            Instant now) {
        this.username = username;
        this.accessTokenEncrypted = accessTokenEncrypted;
        this.tokenExpiresAt = tokenExpiresAt;
        this.tokenInvalidAt = null;
        this.grantedBy = grantedBy;
        this.updatedAt = now;
        if (createdAt == null) {
            this.createdAt = now;
        }
    }

    public void recordWebhookSubscription(Instant failedAt) {
        this.webhookSubscriptionFailedAt = failedAt;
    }

    public void markSynced(Instant at) {
        this.lastSyncedAt = at;
    }

    public void markHistoryImported(Instant at) {
        this.historyImportedAt = at;
        this.historyImportError = null;
        this.historyImportFailedAt = null;
    }

    public void markHistoryImportFailed(HistoryImportFailure failure, Instant at) {
        this.historyImportError = failure;
        this.historyImportFailedAt = at;
    }

    @Override
    public void markWebhookReceived(Instant at) {
        this.lastWebhookAt = at;
    }

    @Override
    public void linkTo(Conversation conversation) {
        conversation.linkToInstagramAccount(this);
    }

    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof MetaConnectedAccount other && getId() != null && getId().equals(other.getId());
    }

    @Override
    public int hashCode() {
        return MetaConnectedAccount.class.hashCode();
    }
}
