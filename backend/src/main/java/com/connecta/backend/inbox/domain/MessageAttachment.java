package com.connecta.backend.inbox.domain;

import com.connecta.backend.org.domain.Organization;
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
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * One image, video, voice note or file sent with a message. It belongs to the message's organization. A file name
 * or content type longer than its column is cut (name) or dropped (type). Media that came from Meta keeps its Meta
 * link in {@code url} and {@code sourceUrl} ({@code sourceUrl} is cleared when the copy fails for good). Once our own copy exists ({@code storedFileId}: a copy of a customer's
 * media, or an agent's upload) members read that copy through the authenticated files route, because Meta's links
 * expire and our files are never public. Rows written before that rule may still hold an unsigned
 * {@code /api/files/{id}} link in {@code url}; the API maps it to the member route on read.
 */
@Entity
@Table(name = "message_attachments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MessageAttachment {

    public static final int FILE_NAME_MAX_LENGTH = 255;
    public static final int CONTENT_TYPE_MAX_LENGTH = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false, updatable = false)
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "message_id", nullable = false, updatable = false)
    private Message message;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16, updatable = false)
    private AttachmentKind kind;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String url;

    @Column(name = "source_url", columnDefinition = "TEXT")
    private String sourceUrl;

    @Column(name = "stored_file_id")
    private UUID storedFileId;

    @Column(name = "mirror_attempted_at")
    private Instant mirrorAttemptedAt;

    @Column(name = "file_name", length = FILE_NAME_MAX_LENGTH, updatable = false)
    private String fileName;

    @Column(name = "content_type", length = CONTENT_TYPE_MAX_LENGTH, updatable = false)
    private String contentType;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public MessageAttachment(Message message, AttachmentKind kind, String url, String fileName, String contentType) {
        this.organization = message.getOrganization();
        this.message = message;
        this.kind = Objects.requireNonNull(kind, "kind");
        this.url = Objects.requireNonNull(url, "url");
        this.fileName = fileName == null || fileName.length() <= FILE_NAME_MAX_LENGTH ? fileName
                : fileName.substring(0, FILE_NAME_MAX_LENGTH);
        this.contentType = contentType == null || contentType.length() > CONTENT_TYPE_MAX_LENGTH ? null
                : contentType;
    }

    /** Media that arrived from Meta: the URL is also kept as the source the copy is downloaded from. */
    public static MessageAttachment fromProvider(Message message, AttachmentKind kind, String url, String fileName,
            String contentType) {
        MessageAttachment attachment = new MessageAttachment(message, kind, url, fileName, contentType);
        attachment.sourceUrl = attachment.url;
        return attachment;
    }

    public boolean isMirrored() {
        return storedFileId != null;
    }

    /** Our copy is stored: members are served it from now on. {@code url} keeps the link it was created with. */
    public void storedAs(UUID storedFileId) {
        this.storedFileId = Objects.requireNonNull(storedFileId, "storedFileId");
    }

    /**
     * The copy failed for good (too large, unsupported type, a link that can never be fetched): drops the source so
     * the mirror never claims it again. {@code url} keeps the Meta link, so a reconcile still knows this media.
     */
    public void giveUpMirror() {
        this.sourceUrl = null;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof MessageAttachment other && getId() != null && getId().equals(other.getId());
    }

    @Override
    public int hashCode() {
        return MessageAttachment.class.hashCode();
    }
}
