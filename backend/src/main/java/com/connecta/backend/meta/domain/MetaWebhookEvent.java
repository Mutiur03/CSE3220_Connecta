package com.connecta.backend.meta.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * One verified Meta webhook delivery, stored as received and queued until the worker processes it. A claim counts
 * an attempt; an event the worker gives up on is marked failed and never claimed again.
 */
@Entity
@Table(name = "meta_webhook_events")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MetaWebhookEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16, updatable = false)
    private WebhookObject object;

    @Column(nullable = false, columnDefinition = "TEXT", updatable = false)
    private String payload;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "failed_at")
    private Instant failedAt;

    public MetaWebhookEvent(WebhookObject object, String payload, Instant receivedAt) {
        this.object = object;
        this.payload = payload;
        this.receivedAt = receivedAt;
    }

    /** Records that a worker claimed the event for one processing attempt. */
    public void recordAttempt(Instant now) {
        this.attempts++;
        this.lastAttemptAt = now;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof MetaWebhookEvent other && getId() != null && getId().equals(other.getId());
    }

    @Override
    public int hashCode() {
        return MetaWebhookEvent.class.hashCode();
    }
}
