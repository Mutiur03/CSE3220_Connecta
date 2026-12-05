package com.connecta.backend.inbox.service.outbound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageAttachmentRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.inbox.service.inbound.MessageStatusChangedEvent;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.transaction.annotation.Transactional;

@ExtendWith(MockitoExtension.class)
class OutboundMessageQueueTests {
    @Mock
    MessageRepository messages;

    @Mock
    MessageAttachmentRepository attachments;

    @Mock
    ConversationRepository conversations;

    @Mock
    ApplicationEventPublisher publisher;

    OutboundMessageQueue queue;

    private final UUID organizationId = UUID.randomUUID();
    private final UUID conversationId = UUID.randomUUID();
    private final Organization organization = new Organization("Acme", "acme");
    private final Conversation thread = new Conversation(organization, Channel.MESSENGER, "psid-1");
    private final Message message = Message.queuedOutbound(thread, null, "hello", TestClock.NOW);
    private final UUID messageId = UUID.randomUUID();
    private final OutboundJob job = new OutboundJob(messageId, organizationId, conversationId, "hello", 1, null, null);

    @BeforeEach
    void setUp() {
        TestUsers.set(organization, "id", organizationId);
        TestUsers.set(thread, "id", conversationId);
        TestUsers.set(message, "id", messageId);
        queue = new OutboundMessageQueue(messages, attachments, conversations, publisher);
    }

    @Nested
    class Claim {
        @Test
        void aLostClaimReadsNothingAndAnnouncesNothing() {
            when(messages.claimQueued(messageId, TestClock.NOW)).thenReturn(0);

            assertTrue(queue.claim(messageId, TestClock.NOW).isEmpty());

            verify(messages, never()).findById(any());
            verify(publisher, never()).publishEvent(any(Object.class));
        }

        @Test
        void aWonClaimReturnsTheTextJobAndAnnouncesTheStatusChange() {
            when(messages.claimQueued(messageId, TestClock.NOW)).thenReturn(1);
            when(messages.findById(messageId)).thenReturn(Optional.of(message));
            when(attachments.findByMessage(organizationId, List.of(messageId))).thenReturn(Map.of());

            OutboundJob claimed = queue.claim(messageId, TestClock.NOW).orElseThrow();

            assertEquals("hello", claimed.text());
            assertFalse(claimed.hasAttachment());
            assertEquals(conversationId, claimed.conversationId());
            verify(publisher).publishEvent(MessageStatusChangedEvent.ofMessage(organizationId, conversationId,
                    messageId, MessageStatus.SENDING, null));
        }

        @Test
        void aWonClaimOfAFileReplyCarriesTheKindAndTheStoredFile() {
            UUID fileId = UUID.randomUUID();
            MessageAttachment file = new MessageAttachment(message, AttachmentKind.IMAGE, "https://x", "a.png",
                    "image/png");
            file.storedAs(fileId);
            when(messages.claimQueued(messageId, TestClock.NOW)).thenReturn(1);
            when(messages.findById(messageId)).thenReturn(Optional.of(message));
            when(attachments.findByMessage(organizationId, List.of(messageId)))
                    .thenReturn(Map.of(messageId, List.of(file)));

            OutboundJob claimed = queue.claim(messageId, TestClock.NOW).orElseThrow();

            assertEquals(AttachmentKind.IMAGE, claimed.attachmentKind());
            assertEquals(fileId, claimed.attachmentFileId());
        }
    }

    @Nested
    class Transitions {
        @Test
        void markSentReportsWhetherThisCallerChangedTheRow() {
            when(messages.markSent(messageId, "mid.1")).thenReturn(1).thenReturn(0);

            assertTrue(queue.markSent(job, "mid.1"));
            assertFalse(queue.markSent(job, "mid.1"));

            verify(publisher).publishEvent(MessageStatusChangedEvent.ofMessage(organizationId, conversationId,
                    messageId, MessageStatus.SENT, null));
        }

        @Test
        void requeueSetsTheDueTime() {
            when(messages.requeue(messageId, TestClock.NOW.plus(Duration.ofMinutes(1)))).thenReturn(1);

            assertTrue(queue.requeue(job, TestClock.NOW.plus(Duration.ofMinutes(1))));
        }

        @Test
        void markUncertainAnnouncesOnlyARealChange() {
            when(messages.markUncertain(messageId)).thenReturn(0);

            assertFalse(queue.markUncertain(job));

            verify(publisher, never()).publishEvent(any(Object.class));
        }

        @Test
        void failingATextReplyKeepsNoAttachmentWork() {
            when(messages.markFailed(messageId, MessageFailureReason.WINDOW_CLOSED)).thenReturn(1);

            assertTrue(queue.fail(job, MessageFailureReason.WINDOW_CLOSED));

            verify(attachments, never()).deleteAll(any());
        }

        @Test
        void failingAFileReplyRemovesItsAttachmentRow() {
            OutboundJob photo = new OutboundJob(messageId, organizationId, conversationId, "[Photo]", 1,
                    AttachmentKind.IMAGE, UUID.randomUUID());
            MessageAttachment file = new MessageAttachment(message, AttachmentKind.IMAGE, "https://x", "a.png",
                    "image/png");
            when(messages.markFailed(messageId, MessageFailureReason.SEND_FAILED)).thenReturn(1);
            when(attachments.findByMessage(organizationId, List.of(messageId)))
                    .thenReturn(Map.of(messageId, List.of(file)));

            assertTrue(queue.fail(photo, MessageFailureReason.SEND_FAILED));

            verify(attachments).deleteAll(List.of(file));
        }

        @Test
        void aReplyThatIsNoLongerSendingIsNotFailedAndKeepsItsAttachment() {
            OutboundJob photo = new OutboundJob(messageId, organizationId, conversationId, "[Photo]", 1,
                    AttachmentKind.IMAGE, UUID.randomUUID());
            when(messages.markFailed(messageId, MessageFailureReason.SEND_FAILED)).thenReturn(0);

            assertFalse(queue.fail(photo, MessageFailureReason.SEND_FAILED));

            verify(attachments, never()).deleteAll(any());
        }

        @Test
        void everyTransitionIsItsOwnTransaction() throws NoSuchMethodException {
            for (var method : List.of(
                    OutboundMessageQueue.class.getMethod("claim", UUID.class, java.time.Instant.class),
                    OutboundMessageQueue.class.getMethod("markSent", OutboundJob.class, String.class),
                    OutboundMessageQueue.class.getMethod("requeue", OutboundJob.class, java.time.Instant.class),
                    OutboundMessageQueue.class.getMethod("fail", OutboundJob.class, MessageFailureReason.class),
                    OutboundMessageQueue.class.getMethod("markUncertain", OutboundJob.class))) {
                assertTrue(method.isAnnotationPresent(Transactional.class), method.getName());
            }
        }
    }

    @Nested
    class Backlog {
        @Test
        void combinesTheQueuedAndSendingCountsWithTheOldestQueuedWriteTime() {
            when(messages.countByStatus(MessageStatus.QUEUED)).thenReturn(3L);
            when(messages.countByStatus(MessageStatus.SENDING)).thenReturn(1L);
            when(messages.oldestQueuedSentAt()).thenReturn(TestClock.NOW);

            assertEquals(new OutboundMessageQueue.Backlog(3, 1, TestClock.NOW), queue.backlog());
        }
    }

    @Nested
    class Sweeping {
        @Test
        void staleQueuedRepliesCarryTheirConversationForRouting() {
            when(messages.findStaleQueued(TestClock.NOW, 10)).thenReturn(List.of(message));

            List<OutboundMessageQueue.QueuedReply> stale = queue.staleQueued(TestClock.NOW, 10);

            assertEquals(List.of(new OutboundMessageQueue.QueuedReply(messageId, conversationId)), stale);
        }

        @Test
        void touchingNothingIsNoQuery() {
            queue.touch(List.of(), TestClock.NOW);

            verify(messages, never()).touchQueued(any(), any());
        }

        @Test
        void expiringStuckRepliesCountsOnlyTheRowsItChanged() {
            Message other = Message.queuedOutbound(thread, null, "second", TestClock.NOW);
            UUID otherId = UUID.randomUUID();
            TestUsers.set(other, "id", otherId);
            when(messages.findStuckSending(TestClock.NOW, Limit.of(10))).thenReturn(List.of(message, other));
            when(messages.markUncertain(messageId)).thenReturn(1);
            when(messages.markUncertain(otherId)).thenReturn(0);

            assertEquals(1, queue.expireStuck(TestClock.NOW, 10));

            ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
            verify(publisher, times(2)).publishEvent(events.capture());
            assertEquals(List.of(MessageStatusChangedEvent.ofMessage(organizationId, conversationId, messageId,
                    MessageStatus.UNCERTAIN, null), new OutboundHeadSettled(conversationId)), events.getAllValues());
        }
    }

    @Nested
    class Waking {
        private void expectEvents(Object... expected) {
            ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
            verify(publisher, times(expected.length)).publishEvent(events.capture());
            assertEquals(List.of(expected), events.getAllValues());
        }

        @Test
        void aReplyThatWasSentReleasesTheOnesBehindIt() {
            when(messages.markSent(messageId, "mid.1")).thenReturn(1);

            queue.markSent(job, "mid.1");

            expectEvents(MessageStatusChangedEvent.ofMessage(organizationId, conversationId, messageId,
                    MessageStatus.SENT, null), new OutboundHeadSettled(conversationId));
        }

        @Test
        void aReplyThatFailedReleasesTheOnesBehindIt() {
            when(messages.markFailed(messageId, MessageFailureReason.TOKEN_INVALID)).thenReturn(1);

            queue.fail(job, MessageFailureReason.TOKEN_INVALID);

            expectEvents(MessageStatusChangedEvent.ofMessage(organizationId, conversationId, messageId,
                    MessageStatus.FAILED, MessageFailureReason.TOKEN_INVALID),
                    new OutboundHeadSettled(conversationId));
        }

        @Test
        void aReplyThatBecameUncertainReleasesTheOnesBehindIt() {
            when(messages.markUncertain(messageId)).thenReturn(1);

            queue.markUncertain(job);

            expectEvents(MessageStatusChangedEvent.ofMessage(organizationId, conversationId, messageId,
                    MessageStatus.UNCERTAIN, null), new OutboundHeadSettled(conversationId));
        }

        @Test
        void aLostTransitionReleasesNothing() {
            when(messages.markSent(messageId, "mid.1")).thenReturn(0);

            queue.markSent(job, "mid.1");

            verify(publisher, never()).publishEvent(any(Object.class));
        }

        @Test
        void aRetryKeepsHoldingTheRepliesBehindItAndIsScheduledForItsDueTime() {
            Instant due = TestClock.NOW.plusSeconds(4);
            when(messages.requeue(messageId, due)).thenReturn(1);

            queue.requeue(job, due);

            expectEvents(MessageStatusChangedEvent.ofMessage(organizationId, conversationId, messageId,
                    MessageStatus.QUEUED, null), new OutboundRetryScheduled(messageId, conversationId, due));
        }

        @Test
        void aRetryThatLostTheRowIsNotScheduled() {
            when(messages.requeue(messageId, TestClock.NOW)).thenReturn(0);

            queue.requeue(job, TestClock.NOW);

            verify(publisher, never()).publishEvent(any(Object.class));
        }
    }

    @Nested
    class NextDue {
        private Message first(MessageStatus status, Instant due) {
            Message first = Message.queuedOutbound(thread, null, "first", TestClock.NOW);
            TestUsers.set(first, "id", messageId);
            TestUsers.set(first, "status", status);
            TestUsers.set(first, "nextAttemptAt", due);
            when(messages.findFirstByConversationIdAndStatusInOrderBySentAtAscIdAsc(conversationId,
                    List.of(MessageStatus.QUEUED, MessageStatus.SENDING))).thenReturn(Optional.of(first));
            return first;
        }

        @Test
        void aQueuedReplyThatIsDueIsTheNextToPublish() {
            first(MessageStatus.QUEUED, TestClock.NOW);

            assertEquals(Optional.of(new OutboundMessageQueue.QueuedReply(messageId, conversationId)),
                    queue.nextDue(conversationId, TestClock.NOW));
        }

        @Test
        void aReplyBeingSentIsNotPublishedAgain() {
            first(MessageStatus.SENDING, null);

            assertEquals(Optional.empty(), queue.nextDue(conversationId, TestClock.NOW));
        }

        @Test
        void aQueuedReplyThatIsNotDueYetWaitsForItsOwnTimer() {
            first(MessageStatus.QUEUED, TestClock.NOW.plusSeconds(1));

            assertEquals(Optional.empty(), queue.nextDue(conversationId, TestClock.NOW));
        }

        @Test
        void aConversationWithNothingUnsentHasNoNext() {
            when(messages.findFirstByConversationIdAndStatusInOrderBySentAtAscIdAsc(conversationId,
                    List.of(MessageStatus.QUEUED, MessageStatus.SENDING))).thenReturn(Optional.empty());

            assertEquals(Optional.empty(), queue.nextDue(conversationId, TestClock.NOW));
        }
    }
}
