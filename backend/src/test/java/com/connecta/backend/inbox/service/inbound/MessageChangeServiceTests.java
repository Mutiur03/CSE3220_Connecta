package com.connecta.backend.inbox.service.inbound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.Participant;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.service.webhook.MessageChange;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class MessageChangeServiceTests {
    private static final MessageChange EDIT = MessageChange.edit(WebhookObject.PAGE, "m.1", "Hello again");
    private static final MessageChange UNSEND = MessageChange.unsend(WebhookObject.PAGE, "m.1");

    private MessageRepository messages;
    private ApplicationEventPublisher publisher;
    private MessageChangeService service;
    private Organization acme;
    private Conversation thread;
    private Message stored;

    @BeforeEach
    void setUp() {
        messages = mock(MessageRepository.class);
        publisher = mock(ApplicationEventPublisher.class);
        service = new MessageChangeService(messages, publisher);
        acme = withId(new Organization("Acme", "acme"));
        thread = withId(new Conversation(acme, Channel.MESSENGER, "customer-1"));
        Participant customer = withId(new Participant(acme, Channel.MESSENGER, "customer-1", null));
        stored = withId(Message.inbound(thread, customer, "m.1", "Helo", TestClock.NOW));
        when(messages.findByOrganizationIdAndExternalMessageId(acme.getId(), "m.1")).thenReturn(Optional.of(stored));
    }

    private static <T> T withId(T entity) {
        TestUsers.set(entity, "id", UUID.randomUUID());
        return entity;
    }

    @Nested
    class Edit {
        @Test
        void replacesTheBodyAndAnnouncesTheMessage() {
            service.apply(acme.getId(), EDIT);

            assertEquals("Hello again", stored.getBody());
            verify(publisher).publishEvent(new MessageReceivedEvent(acme.getId(), thread.getId(), stored.getId(),
                    Channel.MESSENGER, MessageDirection.INBOUND, false));
        }

        @Test
        void aRepeatedEditChangesAndAnnouncesNothing() {
            service.apply(acme.getId(), EDIT);
            service.apply(acme.getId(), EDIT);

            verify(publisher).publishEvent(any(MessageReceivedEvent.class));
        }

        @Test
        void anUnsentMessageIsNeverEditedBack() {
            service.apply(acme.getId(), UNSEND);
            service.apply(acme.getId(), EDIT);

            assertEquals(MessageChange.UNSENT, stored.getBody());
        }
    }

    @Nested
    class Unsend {
        @Test
        void replacesTheBodyWithTheUnsentLabel() {
            service.apply(acme.getId(), UNSEND);

            assertEquals(MessageChange.UNSENT, stored.getBody());
            verify(publisher).publishEvent(any(MessageReceivedEvent.class));
        }

        @Test
        void aRepeatedUnsendAnnouncesOnce() {
            service.apply(acme.getId(), UNSEND);
            service.apply(acme.getId(), UNSEND);

            verify(publisher).publishEvent(any(MessageReceivedEvent.class));
        }
    }

    @Nested
    class Scope {
        @Test
        void aMessageTheOrganizationDoesNotHaveIsIgnored() {
            UUID other = UUID.randomUUID();
            when(messages.findByOrganizationIdAndExternalMessageId(other, "m.1")).thenReturn(Optional.empty());

            service.apply(other, EDIT);

            assertEquals("Helo", stored.getBody());
            verify(publisher, never()).publishEvent(any());
        }
    }
}
