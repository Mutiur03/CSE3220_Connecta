package com.connecta.backend.realtime.service.command;

import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.service.outbound.AttachmentUpload;
import com.connecta.backend.inbox.service.outbound.exception.SendRateLimitedException;
import com.connecta.backend.realtime.service.command.exception.UploadNotFoundException;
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

@Component
@RequiredArgsConstructor
public class PendingUploads {
    static final Duration SLOT_TTL = Duration.ofMinutes(5);
    static final int MAX_SLOTS_PER_USER = 5;
    private static final int SLOT_ID_BYTES = 24;

    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Slot> slots = new ConcurrentHashMap<>();

    private record Slot(UUID organizationId, UUID userId, UUID conversationId, Instant expiresAt,
            AttachmentUpload upload, MessageResponse sent) {
        boolean ownedBy(UUID organizationId, UUID userId, UUID conversationId) {
            return this.organizationId.equals(organizationId) && this.userId.equals(userId)
                    && this.conversationId.equals(conversationId);
        }
    }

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

            return new Slot(slot.organizationId(), slot.userId(), slot.conversationId(), slot.expiresAt(), null,
                    send.apply(slot.upload()));
        });
        return result.sent();
    }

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
