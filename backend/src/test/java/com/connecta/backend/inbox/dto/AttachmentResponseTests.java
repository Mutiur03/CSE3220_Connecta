package com.connecta.backend.inbox.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.domain.Participant;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestClock;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Our own files are answered as a file id for the member route, never as a public link; other links pass. */
class AttachmentResponseTests {

    private static final String META_URL = "https://scontent.fbcdn.net/v/a.jpg?oh=1";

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

        AttachmentResponse response = AttachmentResponse.from(copied);

        assertEquals(fileId, response.fileId());
        assertNull(response.url());
        assertEquals("a.jpg", response.fileName());
        assertEquals("image/jpeg", response.contentType());
    }

    @Test
    void anOlderRowWithAnUnsignedLinkToOurFilesIsReadAsThatFile() {
        MessageAttachment old = new MessageAttachment(message, AttachmentKind.IMAGE,
                "https://api.example.com/api/files/" + fileId, null, null);

        AttachmentResponse response = AttachmentResponse.from(old);

        assertEquals(fileId, response.fileId());
        assertNull(response.url());
    }

    @Test
    void mediaNotCopiedYetKeepsTheProviderLink() {
        AttachmentResponse response = AttachmentResponse.from(MessageAttachment.fromProvider(message,
                AttachmentKind.IMAGE, META_URL, null, null));

        assertNull(response.fileId());
        assertEquals(META_URL, response.url());
    }
}
