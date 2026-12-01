package com.connecta.backend.inbox.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.domain.Participant;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestClock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Our own files are answered as a file id for the member route, never as a public link; other links pass. Media we
 * never copied is marked unavailable once it is older than the mirror's maximum age.
 */
class AttachmentResponseTests {

    private static final String META_URL = "https://scontent.fbcdn.net/v/a.jpg?oh=1";
    private static final Instant EXPIRED_BEFORE = TestClock.NOW.minus(Duration.ofDays(3));

    private final UUID fileId = UUID.randomUUID();
    private final Message message;

    AttachmentResponseTests() {
        Organization acme = new Organization("Acme", "acme");
        Conversation thread = new Conversation(acme, Channel.MESSENGER, "customer-1");
        message = Message.inbound(thread, new Participant(acme, Channel.MESSENGER, "customer-1", null), "m.1",
                "[Photo]", TestClock.NOW);
    }

    @Test
    void aStoredCopyIsItsFileIdWithoutAUrl() {
        MessageAttachment copied = MessageAttachment.fromProvider(message, AttachmentKind.IMAGE, META_URL, "a.jpg",
                "image/jpeg");
        copied.storedAs(fileId);

        AttachmentResponse response = AttachmentResponse.from(copied, EXPIRED_BEFORE);

        assertEquals(fileId, response.fileId());
        assertNull(response.url());
        assertEquals("a.jpg", response.fileName());
        assertEquals("image/jpeg", response.contentType());
    }

    @Test
    void anOlderRowWithAnUnsignedLinkToOurFilesIsReadAsThatFile() {
        MessageAttachment old = new MessageAttachment(message, AttachmentKind.IMAGE,
                "https://api.example.com/api/files/" + fileId, null, null);

        AttachmentResponse response = AttachmentResponse.from(old, EXPIRED_BEFORE);

        assertEquals(fileId, response.fileId());
        assertNull(response.url());
    }

    @Test
    void mediaNotCopiedYetKeepsTheProviderLink() {
        AttachmentResponse response = AttachmentResponse.from(MessageAttachment.fromProvider(message,
                AttachmentKind.IMAGE, META_URL, null, null), EXPIRED_BEFORE);

        assertNull(response.fileId());
        assertEquals(META_URL, response.url());
    }

    @Nested
    class Available {

        @Test
        void mediaNotCopiedWithinTheMirrorAgeIsStillAvailable() {
            MessageAttachment young = created(MessageAttachment.fromProvider(message, AttachmentKind.IMAGE, META_URL,
                    null, null), EXPIRED_BEFORE.plusSeconds(1));

            assertTrue(AttachmentResponse.from(young, EXPIRED_BEFORE).available());
        }

        @Test
        void mediaNeverCopiedAndOlderThanTheMirrorAgeIsNoLongerAvailable() {
            MessageAttachment old = created(MessageAttachment.fromProvider(message, AttachmentKind.FILE, META_URL,
                    "a.pdf", null), EXPIRED_BEFORE);
            old.giveUpMirror();

            AttachmentResponse response = AttachmentResponse.from(old, EXPIRED_BEFORE);

            assertFalse(response.available());
            assertEquals(META_URL, response.url());
        }

        @Test
        void anOldStoredCopyStaysAvailable() {
            MessageAttachment copied = created(MessageAttachment.fromProvider(message, AttachmentKind.IMAGE,
                    META_URL, null, null), EXPIRED_BEFORE.minusSeconds(60));
            copied.storedAs(fileId);

            assertTrue(AttachmentResponse.from(copied, EXPIRED_BEFORE).available());
        }

        @Test
        void anOldInstagramPageLinkStaysAvailable() {
            MessageAttachment link = created(new MessageAttachment(message, AttachmentKind.LINK,
                    "https://www.instagram.com/p/abc/", "Post", null), EXPIRED_BEFORE.minusSeconds(60));

            assertTrue(AttachmentResponse.from(link, EXPIRED_BEFORE).available());
        }

        private static MessageAttachment created(MessageAttachment attachment, Instant at) {
            ReflectionTestUtils.setField(attachment, "createdAt", at);
            return attachment;
        }
    }
}
