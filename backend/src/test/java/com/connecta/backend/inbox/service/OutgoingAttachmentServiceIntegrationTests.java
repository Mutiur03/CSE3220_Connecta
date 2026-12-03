package com.connecta.backend.inbox.service;

import com.connecta.backend.support.SharedPostgres;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.connecta.backend.file.repository.StoredFileRepository;
import com.connecta.backend.file.service.StoredFileContent;
import com.connecta.backend.file.service.StoredFileNotFoundException;
import com.connecta.backend.file.service.StoredFileService;
import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.dto.AttachmentResponse;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.repository.ConversationParticipantRepository;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageAttachmentRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.inbox.repository.ParticipantRepository;
import com.connecta.backend.meta.service.MessagingWindowClosedException;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.repository.MembershipRepository;
import com.connecta.backend.org.repository.OrganizationRepository;
import com.connecta.backend.support.InboxFixtures;
import com.connecta.backend.support.RandomJwtSecret;
import com.connecta.backend.support.StubChannelClients;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.repository.RoleRepository;
import com.connecta.backend.user.repository.UserRepository;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Real PostgreSQL and the real proxies: the file is kept in stored_files (bytea), the reply is stored QUEUED with its
 * attachment row pointing at the stored file and Meta is not called, the signed URL kept on the row serves the file
 * without a token (as Meta fetches it when the queue sends). A second organization can neither read nor delete the
 * file. Skipped when Docker is absent.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false",
        "app.public-base-url=https://api.example.com/"})
@AutoConfigureMockMvc
@Import({TestClock.class, StubChannelClients.class})
@ContextConfiguration(initializers = RandomJwtSecret.class)
class OutgoingAttachmentServiceIntegrationTests extends SharedPostgres {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 7, 7};

    @Autowired
    MockMvc mvc;

    @Autowired
    OutgoingAttachmentService service;

    @Autowired
    StoredFileService files;

    @Autowired
    StubChannelClients meta;

    @Autowired
    UserRepository users;

    @Autowired
    RoleRepository roles;

    @Autowired
    OrganizationRepository organizations;

    @Autowired
    MembershipRepository memberships;

    @Autowired
    ParticipantRepository participants;

    @Autowired
    ConversationRepository conversations;

    @Autowired
    ConversationParticipantRepository links;

    @Autowired
    MessageRepository messages;

    @Autowired
    MessageAttachmentRepository attachments;

    @Autowired
    StoredFileRepository storedFiles;

    @BeforeEach
    void clean() {
        meta.reset();
    }

    @Test
    void storesTheFileQueuesTheReplyWithItsAttachmentAndKeepsASignedUrlMetaCanFetch() throws Exception {
        InboxFixtures fixtures = new InboxFixtures(users, roles, organizations, memberships, participants,
                conversations, links, messages);
        User agent = fixtures.user(Roles.AGENT);
        Organization acme = fixtures.organization("Acme");
        Organization other = fixtures.organization("Other");
        fixtures.join(acme, agent, Roles.AGENT);
        Conversation conversation = fixtures.conversation(acme, Channel.MESSENGER, "Ann", "Hi", TestClock.NOW);

        MessageResponse sent = service.send(agent.getId().toString(), acme.getId(), conversation.getId(),
                new AttachmentUpload(PNG, "image/png", "cat.png"));

        assertEquals(MessageStatus.QUEUED, sent.status());
        assertEquals(0, meta.sends());
        assertEquals("[Photo]", sent.text());
        assertEquals(agent.getId(), sent.senderId());
        AttachmentResponse attachment = sent.attachments().get(0);
        assertEquals(AttachmentKind.IMAGE, attachment.kind());
        UUID fileId = attachment.fileId();
        assertNull(attachment.url());
        String sentUrl = attachments.findByMessage(acme.getId(), List.of(sent.id())).get(sent.id()).get(0).getUrl();
        assertTrue(sentUrl.startsWith("https://api.example.com/api/files/" + fileId + "?expires="), sentUrl);
        assertTrue(sentUrl.contains("&signature="), sentUrl);
        assertEquals(Set.of(sent.id()),
                attachments.findByMessage(acme.getId(), List.of(sent.id())).keySet());

        URI metaFetch = URI.create(sentUrl);
        mvc.perform(get(metaFetch.getPath() + "?" + metaFetch.getRawQuery()))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PNG));

        StoredFileContent stored = files.load(acme.getId(), fileId);
        assertArrayEquals(PNG, stored.bytes());
        assertEquals("image/png", stored.contentType());
        assertEquals("cat.png", stored.fileName());

        assertThrows(StoredFileNotFoundException.class, () -> files.load(other.getId(), fileId));
        files.delete(other.getId(), fileId);
        assertArrayEquals(PNG, files.load(acme.getId(), fileId).bytes());
        files.delete(acme.getId(), fileId);
        assertThrows(StoredFileNotFoundException.class, () -> files.load(acme.getId(), fileId));
    }

    @Test
    void aClosedReplyWindowStoresNoFileAndCallsNoChannel() {
        InboxFixtures fixtures = new InboxFixtures(users, roles, organizations, memberships, participants,
                conversations, links, messages);
        User agent = fixtures.user(Roles.AGENT);
        Organization acme = fixtures.organization("Acme");
        fixtures.join(acme, agent, Roles.AGENT);
        Conversation conversation = fixtures.conversation(acme, Channel.MESSENGER, "Ann", "Hi",
                TestClock.NOW.minus(Duration.ofDays(8)));
        long filesBefore = storedFiles.count();

        assertThrows(MessagingWindowClosedException.class, () -> service.send(agent.getId().toString(),
                acme.getId(), conversation.getId(), new AttachmentUpload(PNG, "image/png", "cat.png")));

        assertEquals(0, meta.sends());
        assertEquals(filesBefore, storedFiles.count());
    }
}
