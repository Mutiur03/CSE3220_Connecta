package com.connecta.backend.meta.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.ViewOnceProperties;
import com.connecta.backend.inbox.service.DisappearingPhotoService;
import com.connecta.backend.inbox.service.IncomingMessageService;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.service.MessageChangeService;
import com.connecta.backend.inbox.service.MessageStatusService;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.meta.domain.MetaProcessedMessage;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.repository.MetaConnectedAccountRepository;
import com.connecta.backend.meta.repository.MetaConnectedPageRepository;
import com.connecta.backend.meta.repository.MetaProcessedMessageRepository;
import com.connecta.backend.meta.repository.MetaViewOnceMarkRepository;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class WebhookEventProcessorTests {

    private static final String PAGE_PAYLOAD = "{\"object\":\"page\",\"entry\":[{\"id\":\"page-1\",\"messaging\":["
            + "{\"sender\":{\"id\":\"customer-1\"},\"timestamp\":1700000000000,\"message\":{\"mid\":\"m.1\",\"text\":\"Hi\"}}]}]}";
    private static final java.time.Instant SENT_AT = java.time.Instant.ofEpochMilli(1700000000000L);

    private MetaConnectedPageRepository pages;
    private MetaConnectedAccountRepository accounts;
    private MetaProcessedMessageRepository processed;
    private IncomingMessageService inbox;
    private MessageChangeService changes;
    private MessageStatusService statuses;
    private MetaViewOnceMarkRepository marks;
    private DisappearingPhotoService storedPhotos;
    private WebhookEventProcessor processor;

    private Organization acme;
    private Organization other;
    private MetaConnectedPage acmePage;
    private MetaConnectedPage otherPage;

    @BeforeEach
    void setUp() {
        pages = mock(MetaConnectedPageRepository.class);
        accounts = mock(MetaConnectedAccountRepository.class);
        processed = mock(MetaProcessedMessageRepository.class);
        inbox = mock(IncomingMessageService.class);
        changes = mock(MessageChangeService.class);
        statuses = mock(MessageStatusService.class);
        marks = mock(MetaViewOnceMarkRepository.class);
        storedPhotos = mock(DisappearingPhotoService.class);
        processor = processorWith(false);
        acme = organization();
        other = organization();
        acmePage = new MetaConnectedPage(acme, "page-1");
        otherPage = new MetaConnectedPage(other, "page-1");
    }

    private WebhookEventProcessor processorWith(boolean hide) {
        ViewOnceService viewOnce = new ViewOnceService(marks, storedPhotos,
                new ViewOnceProperties(hide, null, null), TestClock.FIXED);
        return new WebhookEventProcessor(pages, accounts, processed, new MessagingEventParser(), inbox, changes,
                statuses, viewOnce,
                TestClock.FIXED);
    }

    private static Organization organization() {
        Organization org = new Organization("Org " + UUID.randomUUID(), "org-" + UUID.randomUUID());
        TestUsers.set(org, "id", UUID.randomUUID());
        return org;
    }

    /** Runs every entry of the payload through the processor, as the worker does. */
    private void process(WebhookObject object, String payload) {
        for (JsonNode entry : new ObjectMapper().readTree(payload).path("entry")) {
            processor.processEntry(object, entry);
        }
    }

    private static final long TS = 1700000000123L;
    private static final String ECHO = "{\"object\":\"instagram\",\"entry\":[{\"id\":\"ig-sender\",\"messaging\":["
            + "{\"sender\":{\"id\":\"s\"},\"recipient\":{\"id\":\"r\"},\"timestamp\":" + TS + ","
            + "\"message\":{\"mid\":\"m.echo\",\"is_echo\":true,\"attachments\":[{\"type\":\"ephemeral\","
            + "\"payload\":{}}]}}]}]}";
    private static final String PHOTO = "{\"object\":\"instagram\",\"entry\":[{\"id\":\"ig-1\",\"messaging\":["
            + "{\"sender\":{\"id\":\"c\"},\"timestamp\":" + TS + ",\"message\":{\"mid\":\"m.photo\","
            + "\"attachments\":[{\"type\":\"image\",\"payload\":{\"url\":\"https://cdn.example/a.jpg\"}}]}}]}]}";

    private MetaConnectedAccount routeInstagram(String accountId, Organization org) {
        MetaConnectedAccount account = new MetaConnectedAccount(org, MetaConnectedAccount.PLATFORM_INSTAGRAM,
                accountId);
        when(accounts.findAllByPlatformAndExternalAccountId("INSTAGRAM", accountId)).thenReturn(List.of(account));
        return account;
    }

    private NormalizedMessage delivered() {
        ArgumentCaptor<NormalizedMessage> captor = ArgumentCaptor.forClass(NormalizedMessage.class);
        verify(inbox).receive(any(), captor.capture());
        return captor.getValue();
    }

    @Nested
    class ViewOncePhotos {

        @Test
        void anEchoIsRecordedEvenWhenItsAccountIsNotConnected() {
            process(WebhookObject.INSTAGRAM, ECHO);

            verify(marks).record(TS, TestClock.NOW);
            verify(inbox, never()).receive(any(), any());
        }

        @Test
        void withTheSwitchOffAMarkedPhotoIsStoredAsAPhoto() {
            routeInstagram("ig-1", acme);
            when(marks.existsById(TS)).thenReturn(true);

            process(WebhookObject.INSTAGRAM, PHOTO);

            assertEquals(1, delivered().attachments().size());
            assertEquals("[Photo]", delivered().text());
        }

        @Test
        void withTheSwitchOnAMarkedPhotoIsStoredAsTheNoteWithoutAttachment() {
            processor = processorWith(true);
            routeInstagram("ig-1", acme);
            when(marks.existsById(TS)).thenReturn(true);

            process(WebhookObject.INSTAGRAM, PHOTO);

            assertEquals("[Disappearing photo]", delivered().text());
            assertEquals(List.of(), delivered().attachments());
        }

        @Test
        void withTheSwitchOnAPhotoWithoutAMarkIsUntouched() {
            processor = processorWith(true);
            routeInstagram("ig-1", acme);
            when(marks.existsById(TS)).thenReturn(false);

            process(WebhookObject.INSTAGRAM, PHOTO);

            assertEquals(1, delivered().attachments().size());
        }

        @Test
        void anEchoAfterThePhotoConvertsTheStoredPhotoOfTheRoutedOrganizationOnly() {
            processor = processorWith(true);
            MetaConnectedAccount sender = routeInstagram("ig-sender", acme);

            process(WebhookObject.INSTAGRAM, ECHO);

            verify(storedPhotos).convert(sender.getOrganization().getId(), java.time.Instant.ofEpochMilli(TS));
            verify(storedPhotos, never()).convert(eq(other.getId()), any());
        }

        @Test
        void withTheSwitchOffAnEchoConvertsNothing() {
            routeInstagram("ig-sender", acme);

            process(WebhookObject.INSTAGRAM, ECHO);

            verify(storedPhotos, never()).convert(any(), any());
            verify(marks).record(TS, TestClock.NOW);
        }

        @Test
        void ourOwnDisappearingPhotoIsStoredAsTheNote() {
            routeInstagram("ig-sender", acme);

            process(WebhookObject.INSTAGRAM, ECHO);

            assertEquals("[Disappearing photo]", delivered().text());
            assertEquals(List.of(), delivered().attachments());
        }
    }

    @Nested
    class Routing {

        @Test
        void aMessageIsDeliveredToTheOrganizationThatConnectedThePage() {
            when(pages.findAllByPageId("page-1")).thenReturn(List.of(acmePage));
            when(processed.existsByOrganizationIdAndObjectAndExternalMessageId(any(), any(), anyString()))
                    .thenReturn(false);

            process(WebhookObject.PAGE, PAGE_PAYLOAD);

            ArgumentCaptor<NormalizedMessage> captor = ArgumentCaptor.forClass(NormalizedMessage.class);
            verify(inbox).receive(eq(acmePage), captor.capture());
            assertEquals("m.1", captor.getValue().externalMessageId());
        }

        @Test
        void aPageConnectedByTwoOrganizationsIsDeliveredToBoth() {
            when(pages.findAllByPageId("page-1")).thenReturn(List.of(acmePage, otherPage));
            when(processed.existsByOrganizationIdAndObjectAndExternalMessageId(any(), any(), anyString()))
                    .thenReturn(false);

            process(WebhookObject.PAGE, PAGE_PAYLOAD);

            verify(inbox).receive(acmePage, new NormalizedMessage(WebhookObject.PAGE, "m.1", "customer-1",
                            NormalizedMessage.Direction.INBOUND, "Hi", SENT_AT, List.of()));
            verify(inbox).receive(otherPage, new NormalizedMessage(WebhookObject.PAGE, "m.1", "customer-1",
                            NormalizedMessage.Direction.INBOUND, "Hi", SENT_AT, List.of()));
        }

        @Test
        void aPageNoOrganizationConnectedIsIgnored() {
            when(pages.findAllByPageId("page-1")).thenReturn(List.of());

            process(WebhookObject.PAGE, PAGE_PAYLOAD);

            verify(inbox, never()).receive(any(), any());
            verify(processed, never()).save(any());
        }

        @Test
        void anInstagramEventRoutesByTheAccountNotThePage() {
            MetaConnectedAccount account = new MetaConnectedAccount(acme, MetaConnectedAccount.PLATFORM_INSTAGRAM,
                    "ig-1");
            when(accounts.findAllByPlatformAndExternalAccountId("INSTAGRAM", "ig-1")).thenReturn(List.of(account));
            when(processed.existsByOrganizationIdAndObjectAndExternalMessageId(any(), any(), anyString()))
                    .thenReturn(false);
            String payload = "{\"object\":\"instagram\",\"entry\":[{\"id\":\"ig-1\",\"messaging\":["
                    + "{\"sender\":{\"id\":\"ig-customer\"},\"message\":{\"mid\":\"m.9\",\"text\":\"DM\"}}]}]}";

            process(WebhookObject.INSTAGRAM, payload);

            verify(inbox).receive(any(), any());
        }

        @Test
        void aReadReceiptIsAppliedForEachOrganizationThatConnectedThePageAndNoMessageIsStored() {
            when(pages.findAllByPageId("page-1")).thenReturn(List.of(acmePage, otherPage));
            String payload = "{\"object\":\"page\",\"entry\":[{\"id\":\"page-1\",\"messaging\":["
                    + "{\"sender\":{\"id\":\"customer-1\"},\"read\":{\"watermark\":1700000000000}}]}]}";

            process(WebhookObject.PAGE, payload);

            StatusReceipt read = StatusReceipt.upTo(MessageStatus.READ, WebhookObject.PAGE, "customer-1", SENT_AT);
            verify(statuses).apply(acme.getId(), read);
            verify(statuses).apply(other.getId(), read);
            verify(inbox, never()).receive(any(), any());
        }

        @Test
        void aReceiptForAPageNoOrganizationConnectedIsIgnored() {
            when(pages.findAllByPageId("page-1")).thenReturn(List.of());
            String payload = "{\"object\":\"page\",\"entry\":[{\"id\":\"page-1\",\"messaging\":["
                    + "{\"sender\":{\"id\":\"customer-1\"},\"delivery\":{\"watermark\":1700000000000}}]}]}";

            process(WebhookObject.PAGE, payload);

            verify(statuses, never()).apply(any(), any());
        }
    }

    @Nested
    class Deduplication {

        @Test
        void aRedeliveredMessageIsNotDeliveredAgain() {
            when(pages.findAllByPageId("page-1")).thenReturn(List.of(acmePage));
            when(processed.existsByOrganizationIdAndObjectAndExternalMessageId(acme.getId(), WebhookObject.PAGE,
                    "m.1")).thenReturn(true);

            process(WebhookObject.PAGE, PAGE_PAYLOAD);

            verify(inbox, never()).receive(any(), any());
            verify(processed, never()).save(any());
        }

        @Test
        void aNewMessageIsRecordedBeforeItIsPublished() {
            when(pages.findAllByPageId("page-1")).thenReturn(List.of(acmePage));
            when(processed.existsByOrganizationIdAndObjectAndExternalMessageId(any(), any(), anyString()))
                    .thenReturn(false);

            process(WebhookObject.PAGE, PAGE_PAYLOAD);

            ArgumentCaptor<MetaProcessedMessage> captor = ArgumentCaptor.forClass(MetaProcessedMessage.class);
            verify(processed).save(captor.capture());
            assertEquals(acme, captor.getValue().getOrganization());
            assertEquals("m.1", captor.getValue().getExternalMessageId());
            assertTrue(captor.getValue().getProcessedAt() != null);
        }

        @Test
        void theSameMidInAnotherOrganizationIsStillDelivered() {
            when(pages.findAllByPageId("page-1")).thenReturn(List.of(acmePage, otherPage));
            when(processed.existsByOrganizationIdAndObjectAndExternalMessageId(acme.getId(), WebhookObject.PAGE, "m.1"))
                    .thenReturn(true);
            when(processed.existsByOrganizationIdAndObjectAndExternalMessageId(eq(other.getId()), eq(WebhookObject.PAGE),
                    eq("m.1"))).thenReturn(false);

            process(WebhookObject.PAGE, PAGE_PAYLOAD);

            verify(inbox, never()).receive(eq(acmePage), any());
            verify(inbox).receive(eq(otherPage), any());
            verify(inbox).receive(any(), any());
        }
    }

    @Nested
    class WebhookHealth {

        @Test
        void everyRoutedConnectionRecordsWhenTheWebhookArrived() {
            when(pages.findAllByPageId("page-1")).thenReturn(List.of(acmePage, otherPage));

            process(WebhookObject.PAGE, PAGE_PAYLOAD);

            assertEquals(TestClock.NOW, acmePage.getLastWebhookAt());
            assertEquals(TestClock.NOW, otherPage.getLastWebhookAt());
        }

        @Test
        void aRoutedInstagramAccountRecordsIt() {
            MetaConnectedAccount account = new MetaConnectedAccount(acme, MetaConnectedAccount.PLATFORM_INSTAGRAM,
                    "ig-1");
            when(accounts.findAllByPlatformAndExternalAccountId("INSTAGRAM", "ig-1")).thenReturn(List.of(account));
            String payload = "{\"object\":\"instagram\",\"entry\":[{\"id\":\"ig-1\"}]}";

            process(WebhookObject.INSTAGRAM, payload);

            assertEquals(TestClock.NOW, account.getLastWebhookAt());
        }

        @Test
        void aConnectionNotNamedByTheEventIsLeftUnchanged() {
            MetaConnectedPage unrelated = new MetaConnectedPage(acme, "page-2");
            when(pages.findAllByPageId("page-1")).thenReturn(List.of(acmePage));

            process(WebhookObject.PAGE, PAGE_PAYLOAD);

            assertNull(unrelated.getLastWebhookAt());
        }

        @Test
        void anUnroutedIdChangesNothing() {
            when(pages.findAllByPageId("page-1")).thenReturn(List.of());

            process(WebhookObject.PAGE, PAGE_PAYLOAD);

            assertNull(acmePage.getLastWebhookAt());
        }
    }

    @Nested
    class EditsAndUnsends {

        private static final String EDIT = "{\"object\":\"page\",\"entry\":[{\"id\":\"page-1\",\"messaging\":["
                + "{\"sender\":{\"id\":\"customer-1\"},\"timestamp\":1700000000000,"
                + "\"message_edit\":{\"mid\":\"m.1\",\"text\":\"Hi there\",\"num_edit\":1}}]}]}";
        private static final String UNSEND = "{\"object\":\"instagram\",\"entry\":[{\"id\":\"ig-1\",\"messaging\":["
                + "{\"sender\":{\"id\":\"c\"},\"timestamp\":1700000000000,"
                + "\"message\":{\"mid\":\"m.2\",\"is_deleted\":true}}]}]}";

        @Test
        void anEditIsAppliedForEveryOwningOrganizationAndBypassesTheNewMessageRecord() {
            when(pages.findAllByPageId("page-1")).thenReturn(List.of(acmePage, otherPage));
            when(processed.existsByOrganizationIdAndObjectAndExternalMessageId(any(), any(), anyString()))
                    .thenReturn(true);

            process(WebhookObject.PAGE, EDIT);

            MessageChange edit = MessageChange.edit(WebhookObject.PAGE, "m.1", "Hi there");
            verify(changes).apply(acme.getId(), edit);
            verify(changes).apply(other.getId(), edit);
            verify(inbox, never()).receive(any(), any());
            verify(processed, never()).save(any());
        }

        @Test
        void anUnsendIsAppliedAndNeverStoredAsANewMessage() {
            routeInstagram("ig-1", acme);

            process(WebhookObject.INSTAGRAM, UNSEND);

            verify(changes).apply(acme.getId(), MessageChange.unsend(WebhookObject.INSTAGRAM, "m.2"));
            verify(inbox, never()).receive(any(), any());
        }

        @Test
        void aChangeForAnUnconnectedAccountIsIgnored() {
            when(pages.findAllByPageId("page-1")).thenReturn(List.of());

            process(WebhookObject.PAGE, EDIT);

            verify(changes, never()).apply(any(), any());
        }

        @Test
        void aRepeatedChangeIsHandedOnAgainForTheServiceToIgnore() {
            when(pages.findAllByPageId("page-1")).thenReturn(List.of(acmePage));

            process(WebhookObject.PAGE, EDIT);
            process(WebhookObject.PAGE, EDIT);

            verify(changes, times(2)).apply(acme.getId(),
                    MessageChange.edit(WebhookObject.PAGE, "m.1", "Hi there"));
            verify(inbox, never()).receive(any(), any());
        }
    }
}
