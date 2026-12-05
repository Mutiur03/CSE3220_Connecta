package com.connecta.backend.realtime.service;

import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.service.AttachmentUpload;
import com.connecta.backend.inbox.service.SendRateLimitedException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Files on their way into a reply. A socket command reserves a slot for one user and conversation; the browser puts
 * the file into it over HTTP; a socket send then queues it once. A repeated send of the same slot is answered with
 * the reply it already made, so a lost answer never sends a file twice. Nothing reaches the database before the
 * send, so an abandoned upload leaves nothing behind: it simply expires.
 * <p>
 * ponytail: in memory, like the socket tickets and sessions, so it holds on one backend instance; move it to the
 * database or a shared cache when the backend runs on more than one.
 */
@Component
@RequiredArgsConstructor
public class PendingUploads {

    static final Duration SLOT_TTL = Duration.ofMinutes(5);
    static final int MAX_SLOTS_PER_USER = 5;
    private static final int SLOT_ID_BYTES = 24;

    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Slot> slots = new ConcurrentHashMap<>();

    /** One slot: whose it is, the file once uploaded, and the reply once sent. */
    private record Slot(UUID organizationId, UUID userId, UUID conversationId, Instant expiresAt,
            AttachmentUpload upload, MessageResponse sent) {

        boolean ownedBy(UUID organizationId, UUID userId, UUID conversationId) {
            return this.organizationId.equals(organizationId) && this.userId.equals(userId)
                    && this.conversationId.equals(conversationId);
        }
    }

    /** A new empty slot for the user's file in this conversation; a user holding too many gets none. */
    public String reserve(UUID organizationId, UUID userId, UUID conversationId) {
        Instant now = clock.instant();
        long held = slots.values().stream()
                .filter(s -> s.userId().equals(userId) && s.expiresAt().isAfter(now)).count();
        if (held >= MAX_SLOTS_PER_USER) {
            throw new SendRateLimitedException(SLOT_TTL);
        }
        String id = newId();
        slots.put(id, new Slot(organizationId, userId, conversationId, now.plus(SLOT_TTL), null, null));
        return id;
    }

    /** Puts the file into an empty, live slot. False for an unknown, expired or already filled one. */
    public boolean fill(String id, AttachmentUpload upload) {
        Instant now = clock.instant();
        boolean[] filled = {false};
        slots.computeIfPresent(id, (key, slot) -> {
            if (slot.upload() != null || slot.sent() != null || !slot.expiresAt().isAfter(now)) {
                return slot;
            }
            filled[0] = true;
            return new Slot(slot.organizationId(), slot.userId(), slot.conversationId(), slot.expiresAt(), upload,
                    null);
        });
        return filled[0];
    }

    /**
     * Sends the slot's file once with {@code send} and remembers the reply; a repeat answers with that reply. Only
     * the slot's own user, organization and conversation may; anything else is {@link UploadNotFoundException}.
     */
    public MessageResponse sendOnce(String id, UUID organizationId, UUID userId, UUID conversationId,
            Function<AttachmentUpload, MessageResponse> send) {
        Instant now = clock.instant();
        Slot result = slots.compute(id, (key, slot) -> {
            if (slot == null || !slot.ownedBy(organizationId, userId, conversationId)) {
                throw new UploadNotFoundException();
            }
            if (slot.sent() != null) {
                return slot;
            }
            if (slot.upload() == null || !slot.expiresAt().isAfter(now)) {
                throw new UploadNotFoundException();
            }
            // Inside compute, so two frames for one slot never both send. The reply is kept for the rest of the
            // slot's life, so a late resend still finds it; the bytes go.
            return new Slot(slot.organizationId(), slot.userId(), slot.conversationId(), slot.expiresAt(), null,
                    send.apply(slot.upload()));
        });
        return result.sent();
    }

    /** Drops expired slots, files and remembered replies alike. */
    @Scheduled(fixedDelayString = "PT1M")
    public void sweep() {
        Instant now = clock.instant();
        slots.values().removeIf(slot -> !slot.expiresAt().isAfter(now));
    }

    private String newId() {
        byte[] bytes = new byte[SLOT_ID_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
