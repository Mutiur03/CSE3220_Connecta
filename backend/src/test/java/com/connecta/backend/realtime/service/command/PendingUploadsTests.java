package com.connecta.backend.realtime.service.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.service.outbound.AttachmentUpload;
import com.connecta.backend.inbox.service.outbound.exception.SendRateLimitedException;
import com.connecta.backend.realtime.service.command.exception.UploadNotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class PendingUploadsTests {
    private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

    private final UUID org = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private final UUID conversation = UUID.randomUUID();
    private final AttachmentUpload file = new AttachmentUpload(new byte[] {1, 2}, "image/png", "a.png");
    private final MessageResponse sent = new MessageResponse(UUID.randomUUID(), MessageDirection.OUTBOUND,
            MessageStatus.QUEUED, null, "[Photo]", NOW, user, "Agent", List.of());
    private final List<AttachmentUpload> sends = new ArrayList<>();

    private Instant now = NOW;
    private final Clock clock = new Clock() {
        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };

    private PendingUploads at(Instant start) {
        now = start;
        return new PendingUploads(clock);
    }

    private MessageResponse send(AttachmentUpload upload) {
        sends.add(upload);
        return sent;
    }

    @Nested
    class SendOnce {
        @Test
        void sendsTheUploadedFileOnceAndAnswersARepeatWithTheSameReply() {
            PendingUploads uploads = at(NOW);
            String slot = uploads.reserve(org, user, conversation);
            assertThat(uploads.fill(slot, file)).isTrue();

            MessageResponse first = uploads.sendOnce(slot, org, user, conversation, PendingUploadsTests.this::send);
            MessageResponse again = uploads.sendOnce(slot, org, user, conversation, PendingUploadsTests.this::send);

            assertThat(first).isSameAs(sent).isSameAs(again);
            assertThat(sends).containsExactly(file);
        }

        @Test
        void anotherUserOrConversationCannotUseTheSlot() {
            PendingUploads uploads = at(NOW);
            String slot = uploads.reserve(org, user, conversation);
            uploads.fill(slot, file);

            assertThatThrownBy(() -> uploads.sendOnce(slot, org, UUID.randomUUID(), conversation, PendingUploadsTests.this::send))
                    .isInstanceOf(UploadNotFoundException.class);
            assertThatThrownBy(() -> uploads.sendOnce(slot, org, user, UUID.randomUUID(), PendingUploadsTests.this::send))
                    .isInstanceOf(UploadNotFoundException.class);
            assertThat(sends).isEmpty();
        }

        @Test
        void anEmptyOrUnknownSlotSendsNothing() {
            PendingUploads uploads = at(NOW);
            String slot = uploads.reserve(org, user, conversation);

            assertThatThrownBy(() -> uploads.sendOnce(slot, org, user, conversation, PendingUploadsTests.this::send))
                    .isInstanceOf(UploadNotFoundException.class);
            assertThatThrownBy(() -> uploads.sendOnce("nope", org, user, conversation, PendingUploadsTests.this::send))
                    .isInstanceOf(UploadNotFoundException.class);
        }

        @Test
        void aFailedSendKeepsTheFileForARetry() {
            PendingUploads uploads = at(NOW);
            String slot = uploads.reserve(org, user, conversation);
            uploads.fill(slot, file);

            assertThatThrownBy(() -> uploads.sendOnce(slot, org, user, conversation, upload -> {
                throw new IllegalStateException("db down");
            })).isInstanceOf(IllegalStateException.class);

            assertThat(uploads.sendOnce(slot, org, user, conversation, PendingUploadsTests.this::send)).isSameAs(sent);
        }
    }

    @Nested
    class Slots {
        @Test
        void takesOneFileOnly() {
            PendingUploads uploads = at(NOW);
            String slot = uploads.reserve(org, user, conversation);

            assertThat(uploads.fill(slot, file)).isTrue();
            assertThat(uploads.fill(slot, file)).isFalse();
            assertThat(uploads.fill("unknown", file)).isFalse();
        }

        @Test
        void anExpiredSlotTakesNoFileAndIsSweptAwayWithItsReply() {
            PendingUploads uploads = at(NOW);
            String empty = uploads.reserve(org, user, conversation);
            String used = uploads.reserve(org, user, conversation);
            uploads.fill(used, file);
            uploads.sendOnce(used, org, user, conversation, PendingUploadsTests.this::send);

            now = NOW.plus(PendingUploads.SLOT_TTL);
            uploads.sweep();

            assertThat(uploads.fill(empty, file)).isFalse();
            assertThatThrownBy(() -> uploads.sendOnce(used, org, user, conversation,
                    PendingUploadsTests.this::send)).isInstanceOf(UploadNotFoundException.class);
        }

        @Test
        void aUserHoldsOnlyAFewSlotsAtOnce() {
            PendingUploads uploads = at(NOW);
            for (int i = 0; i < PendingUploads.MAX_SLOTS_PER_USER; i++) {
                uploads.reserve(org, user, conversation);
            }

            assertThatThrownBy(() -> uploads.reserve(org, user, conversation))
                    .isInstanceOf(SendRateLimitedException.class);
            assertThat(uploads.reserve(org, UUID.randomUUID(), conversation)).isNotBlank();
        }

        @Test
        void slotIdsAreLongAndUnguessable() {
            PendingUploads uploads = at(NOW);

            String a = uploads.reserve(org, user, conversation);
            String b = uploads.reserve(org, user, conversation);

            assertThat(a).hasSizeGreaterThanOrEqualTo(32).isNotEqualTo(b);
        }
    }
}
