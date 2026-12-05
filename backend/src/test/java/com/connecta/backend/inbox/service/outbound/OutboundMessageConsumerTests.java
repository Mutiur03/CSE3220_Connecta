package com.connecta.backend.inbox.service.outbound;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.OutboundQueueProperties;
import com.connecta.backend.file.service.StoredFileService;
import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import com.connecta.backend.meta.service.channel.AttachmentChannelClient;
import com.connecta.backend.meta.service.channel.AttachmentChannelClientFactory;
import com.connecta.backend.meta.service.channel.ChannelClient;
import com.connecta.backend.meta.service.channel.ChannelClientFactory;
import com.connecta.backend.meta.service.channel.exception.ChannelDeliveryUnknownException;
import com.connecta.backend.meta.service.channel.exception.ChannelSendFailedException;
import com.connecta.backend.meta.service.channel.exception.ChannelThrottledException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.channel.exception.ChannelUnreachableException;
import com.connecta.backend.meta.service.channel.exception.MessagingWindowClosedException;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestClock;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.dao.DataIntegrityViolationException;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OutboundMessageConsumerTests {
    private static final OutboundQueueProperties PROPERTIES = OutboundQueueProperties.defaults();
    private static final String URL = "https://api.example.com/api/files/signed";

    @Mock
    OutboundMessageQueue queue;

    @Mock
    ChannelClientFactory channels;

    @Mock
    ChannelClient client;

    @Mock
    AttachmentChannelClientFactory attachmentChannels;

    @Mock
    AttachmentChannelClient attachmentClient;

    @Mock
    MessagingEligibilityService eligibility;

    @Mock
    StoredFileService files;

    OutboundMessageConsumer consumer;

    private final UUID messageId = UUID.randomUUID();
    private final UUID organizationId = UUID.randomUUID();
    private final UUID conversationId = UUID.randomUUID();
    private final UUID fileId = UUID.randomUUID();
    private final Conversation thread = new Conversation(new Organization("Acme", "acme"), Channel.MESSENGER,
            "psid-1");
    private final OutboundJob text = new OutboundJob(messageId, organizationId, conversationId, "hello", 1, null,
            null);
    private final OutboundJob photo = new OutboundJob(messageId, organizationId, conversationId, "[Photo]", 1,
            AttachmentKind.IMAGE, fileId);

    @BeforeEach
    void setUp() {
        RandomGenerator midpoint = () -> Long.MIN_VALUE;
        consumer = new OutboundMessageConsumer(queue, channels, attachmentChannels, eligibility, files,
                new OutboundRetryPolicy(PROPERTIES, midpoint), new OutboundDeliveryMetrics(meters), TestClock.FIXED);
    }

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final OutboundJob timed = new OutboundJob(messageId, organizationId, conversationId, "hello", 1, null,
            null, TestClock.NOW.minusSeconds(3));

    @Nested
    class Metrics {
        private Timer delivery(String outcome) {
            return meters.find(OutboundDeliveryMetrics.DELIVERY).tag(OutboundDeliveryMetrics.OUTCOME_TAG, outcome)
                    .timer();
        }

        @Test
        void aSentReplyRecordsItsFirstQueueWaitAndItsDeliveryTime() {
            claimed(timed);
            textChannel();
            when(client.send(thread, "hello", ReplyEligibility.STANDARD)).thenReturn("mid.1");
            when(queue.markSent(timed, "mid.1")).thenReturn(true);

            consumer.handle(messageId);

            Timer wait = meters.get(OutboundDeliveryMetrics.QUEUE_WAIT).timer();
            assertEquals(1, wait.count());
            assertEquals(3000, wait.totalTime(TimeUnit.MILLISECONDS));
            assertEquals(1, delivery("sent").count());
        }

        @Test
        void aRetryClaimDoesNotRecordTheQueueWaitAgain() {
            OutboundJob retry = new OutboundJob(messageId, organizationId, conversationId, "hello", 2, null, null,
                    TestClock.NOW.minusSeconds(30));
            claimed(retry);
            textChannel();
            when(client.send(thread, "hello", ReplyEligibility.STANDARD)).thenReturn("mid.1");
            when(queue.markSent(retry, "mid.1")).thenReturn(true);

            consumer.handle(messageId);

            assertNull(meters.find(OutboundDeliveryMetrics.QUEUE_WAIT).timer());
            assertEquals(30000, delivery("sent").totalTime(TimeUnit.MILLISECONDS));
        }

        @Test
        void aFailedReplyRecordsAFailedDelivery() {
            claimed(timed);
            textChannel();
            when(client.send(thread, "hello", ReplyEligibility.STANDARD))
                    .thenThrow(new ChannelTokenExpiredException());
            when(queue.fail(any(), any())).thenReturn(true);

            consumer.handle(messageId);

            assertEquals(1, delivery("failed").count());
        }

        @Test
        void aReplyThatLostTheRaceIsNotRecorded() {
            claimed(timed);
            textChannel();
            when(client.send(thread, "hello", ReplyEligibility.STANDARD)).thenReturn("mid.1");
            when(queue.markSent(timed, "mid.1")).thenReturn(false);

            consumer.handle(messageId);

            assertNull(delivery("sent"));
        }

        @Test
        void aReplyOfUnknownAgeRecordsNothing() {
            claimed(text);
            textChannel();
            when(client.send(thread, "hello", ReplyEligibility.STANDARD)).thenReturn("mid.1");
            when(queue.markSent(text, "mid.1")).thenReturn(true);

            consumer.handle(messageId);

            assertNull(meters.find(OutboundDeliveryMetrics.QUEUE_WAIT).timer());
            assertNull(delivery("sent"));
        }
    }

    private void claimed(OutboundJob job) {
        when(queue.claim(messageId, TestClock.NOW)).thenReturn(Optional.of(job));
        when(queue.conversationOf(job)).thenReturn(thread);
        when(eligibility.requireReplyAllowed(thread)).thenReturn(ReplyEligibility.STANDARD);
    }

    private void textChannel() {
        when(channels.forChannel(Channel.MESSENGER)).thenReturn(client);
    }

    @Nested
    class Success {
        @Test
        void aTextReplyIsSentOnceAndMarkedSentWithMetasId() {
            claimed(text);
            textChannel();
            when(client.send(thread, "hello", ReplyEligibility.STANDARD)).thenReturn("mid.1");
            when(queue.markSent(text, "mid.1")).thenReturn(true);

            assertTrue(consumer.handle(messageId));

            verify(client).send(thread, "hello", ReplyEligibility.STANDARD);
            verify(queue).markSent(text, "mid.1");
        }

        @Test
        void anAttachmentIsSentWithAFreshSignedLinkForTheStoredFile() {
            claimed(photo);
            when(attachmentChannels.forChannel(Channel.MESSENGER)).thenReturn(attachmentClient);
            when(files.publicUrl(fileId)).thenReturn(URL);
            when(attachmentClient.sendAttachment(thread, AttachmentKind.IMAGE, URL, ReplyEligibility.STANDARD))
                    .thenReturn("mid.2");

            assertTrue(consumer.handle(messageId));

            verify(queue).markSent(photo, "mid.2");
            verify(files, never()).delete(any(), any());
        }

        @Test
        void aHumanAgentDecisionIsPassedToTheChannel() {
            when(queue.claim(messageId, TestClock.NOW)).thenReturn(Optional.of(text));
            when(queue.conversationOf(text)).thenReturn(thread);
            when(eligibility.requireReplyAllowed(thread)).thenReturn(ReplyEligibility.HUMAN_AGENT);
            textChannel();
            when(client.send(thread, "hello", ReplyEligibility.HUMAN_AGENT)).thenReturn("mid.3");

            consumer.handle(messageId);

            verify(queue).markSent(text, "mid.3");
        }

        @Test
        void anEchoThatConfirmedTheReplyFirstIsNotAnError() {
            claimed(text);
            textChannel();
            when(client.send(any(), any(), any())).thenReturn("mid.1");
            when(queue.markSent(text, "mid.1")).thenReturn(false);

            assertDoesNotThrow(() -> consumer.handle(messageId));
        }
    }

    @Nested
    class ClaimLost {
        @Test
        void aReplyThatIsNotQueuedNotDueOrBehindAnEarlierOneIsSkippedWithoutAMetaCall() {
            when(queue.claim(messageId, TestClock.NOW)).thenReturn(Optional.empty());

            assertFalse(consumer.handle(messageId));

            verifyNoInteractions(channels, attachmentChannels, eligibility, files);
        }
    }

    @Nested
    class ResultThatCannotBeStored {
        @Test
        void aReplyMetAcceptedButWhoseResultCannotBeStoredBecomesUncertainAtOnce() {
            claimed(text);
            textChannel();
            when(client.send(any(), any(), any())).thenReturn("mid.dup");
            when(queue.markSent(text, "mid.dup")).thenThrow(new DataIntegrityViolationException("duplicate"));

            assertTrue(consumer.handle(messageId));

            verify(queue).markUncertain(text);
            verify(queue, never()).requeue(any(), any());
            verify(queue, never()).fail(any(), any());
        }

        @Test
        void theReplyIsNeverSentAgainEvenWhenTheStoreFailed() {
            claimed(text);
            textChannel();
            when(client.send(any(), any(), any())).thenReturn("mid.dup");
            when(queue.markSent(text, "mid.dup")).thenThrow(new DataIntegrityViolationException("duplicate"));

            consumer.handle(messageId);

            verify(client).send(any(), any(), any());
        }

        @Test
        void ifEvenTheUncertainUpdateFailsTheBrokerStillGetsAnAnswerAndTheSweeperIsTheNet() {
            claimed(text);
            textChannel();
            when(client.send(any(), any(), any())).thenReturn("mid.dup");
            when(queue.markSent(text, "mid.dup")).thenThrow(new DataIntegrityViolationException("duplicate"));
            when(queue.markUncertain(text)).thenThrow(new IllegalStateException("database down"));

            assertDoesNotThrow(() -> consumer.onMessage(messageId.toString()));
        }
    }

    @Nested
    class CertainFailureThatIsRetried {
        @Test
        void aThrottleGoesBackToQueuedDueAfterMetasRegainTime() {
            claimed(text);
            textChannel();
            when(client.send(any(), any(), any()))
                    .thenThrow(new ChannelThrottledException(Duration.ofMinutes(3), new IOException("x")));

            consumer.handle(messageId);

            verify(queue).requeue(text, TestClock.NOW.plus(Duration.ofMinutes(3)));
            verify(queue, never()).markUncertain(any());
            verify(queue, never()).fail(any(), any());
        }

        @Test
        void aThrottleWithoutAWaitBacksOffLongerWithEveryAttempt() {
            OutboundJob third = new OutboundJob(messageId, organizationId, conversationId, "hello", 3, null, null);
            claimed(third);
            textChannel();
            when(client.send(any(), any(), any())).thenThrow(new ChannelThrottledException(null, null));

            consumer.handle(messageId);

            verify(queue).requeue(third, TestClock.NOW.plus(PROPERTIES.retryBackoff().multipliedBy(3)));
        }

        @Test
        void aConnectionThatCouldNotBeOpenedIsRetriedOnTheShortConnectSchedule() {
            claimed(text);
            textChannel();
            when(client.send(any(), any(), any())).thenThrow(new ChannelUnreachableException(new IOException("x")));

            consumer.handle(messageId);

            verify(queue).requeue(text, TestClock.NOW.plus(PROPERTIES.connectBackoff().get(0)));
        }

        @Test
        void theConnectWaitGrowsWithEveryFailedAttempt() {
            OutboundJob fourth = new OutboundJob(messageId, organizationId, conversationId, "hello", 4, null, null);
            claimed(fourth);
            textChannel();
            when(client.send(any(), any(), any())).thenThrow(new ChannelUnreachableException(new IOException("x")));

            consumer.handle(messageId);

            verify(queue).requeue(fourth, TestClock.NOW.plus(PROPERTIES.connectBackoff().get(3)));
        }

        @Test
        void aReplyThatKeepsFailingToConnectIsGivenUpAfterItsOwnAttemptLimit() {
            OutboundJob last = new OutboundJob(messageId, organizationId, conversationId, "hello",
                    PROPERTIES.connectMaxAttempts(), null, null);
            claimed(last);
            textChannel();
            when(client.send(any(), any(), any())).thenThrow(new ChannelUnreachableException(new IOException("x")));
            when(queue.fail(last, MessageFailureReason.RETRIES_EXHAUSTED)).thenReturn(true);

            consumer.handle(messageId);

            verify(queue).fail(last, MessageFailureReason.RETRIES_EXHAUSTED);
            verify(queue, never()).requeue(any(), any());
        }

        @Test
        void aThrottleStillStopsAtTheThrottleLimitNotTheLongerConnectLimit() {
            OutboundJob last = new OutboundJob(messageId, organizationId, conversationId, "hello",
                    PROPERTIES.maxAttempts(), null, null);
            claimed(last);
            textChannel();
            when(client.send(any(), any(), any())).thenThrow(new ChannelThrottledException(null, null));
            when(queue.fail(last, MessageFailureReason.RETRIES_EXHAUSTED)).thenReturn(true);

            consumer.handle(messageId);

            verify(queue).fail(last, MessageFailureReason.RETRIES_EXHAUSTED);
        }

        @Test
        void theLastAllowedAttemptFailsTheReplyInsteadOfRetryingAndDeletesItsFile() {
            OutboundJob last = new OutboundJob(messageId, organizationId, conversationId, "[Photo]",
                    PROPERTIES.maxAttempts(), AttachmentKind.IMAGE, fileId);
            claimed(last);
            when(attachmentChannels.forChannel(Channel.MESSENGER)).thenReturn(attachmentClient);
            when(files.publicUrl(fileId)).thenReturn(URL);
            when(attachmentClient.sendAttachment(any(), any(), any(), any()))
                    .thenThrow(new ChannelThrottledException(null, null));
            when(queue.fail(last, MessageFailureReason.RETRIES_EXHAUSTED)).thenReturn(true);

            consumer.handle(messageId);

            verify(queue).fail(last, MessageFailureReason.RETRIES_EXHAUSTED);
            verify(queue, never()).requeue(any(), any());
            verify(files).delete(organizationId, fileId);
        }
    }

    @Nested
    class PermanentFailure {
        @Test
        void aClosedWindowFoundWhenTheQueueSendsFailsTheReplyWithoutCallingMeta() {
            when(queue.claim(messageId, TestClock.NOW)).thenReturn(Optional.of(text));
            when(queue.conversationOf(text)).thenReturn(thread);
            when(eligibility.requireReplyAllowed(thread)).thenThrow(new MessagingWindowClosedException("closed"));

            consumer.handle(messageId);

            verify(queue).fail(text, MessageFailureReason.WINDOW_CLOSED);
            verifyNoInteractions(channels);
        }

        @Test
        void aRejectedTokenFailsTheReply() {
            claimed(text);
            textChannel();
            when(client.send(any(), any(), any())).thenThrow(new ChannelTokenExpiredException());

            consumer.handle(messageId);

            verify(queue).fail(text, MessageFailureReason.TOKEN_INVALID);
            verify(queue, never()).requeue(any(), any());
        }

        @Test
        void aRejectionByMetaFailsTheReplyAndDeletesTheStoredFile() {
            claimed(photo);
            when(attachmentChannels.forChannel(Channel.MESSENGER)).thenReturn(attachmentClient);
            when(files.publicUrl(fileId)).thenReturn(URL);
            when(attachmentClient.sendAttachment(any(), any(), any(), any()))
                    .thenThrow(new ChannelSendFailedException("rejected"));
            when(queue.fail(photo, MessageFailureReason.SEND_FAILED)).thenReturn(true);

            consumer.handle(messageId);

            verify(files).delete(organizationId, fileId);
        }

        @Test
        void aTextReplyThatFailsDeletesNoFile() {
            claimed(text);
            textChannel();
            when(client.send(any(), any(), any())).thenThrow(new ChannelSendFailedException("rejected"));
            when(queue.fail(text, MessageFailureReason.SEND_FAILED)).thenReturn(true);

            consumer.handle(messageId);

            verify(files, never()).delete(any(), any());
        }

        @Test
        void aFailedFileCleanupDoesNotHideTheFailure() {
            claimed(photo);
            when(attachmentChannels.forChannel(Channel.MESSENGER)).thenReturn(attachmentClient);
            when(files.publicUrl(fileId)).thenReturn(URL);
            when(attachmentClient.sendAttachment(any(), any(), any(), any()))
                    .thenThrow(new ChannelSendFailedException("rejected"));
            when(queue.fail(photo, MessageFailureReason.SEND_FAILED)).thenReturn(true);
            doThrow(new IllegalStateException("db")).when(files).delete(organizationId, fileId);

            assertDoesNotThrow(() -> consumer.handle(messageId));
        }
    }

    @Nested
    class UnknownOutcome {
        @Test
        void aTimeoutAfterTheRequestLeftIsUncertainAndNeverRetriedAndTheFileIsKept() {
            claimed(photo);
            when(attachmentChannels.forChannel(Channel.MESSENGER)).thenReturn(attachmentClient);
            when(files.publicUrl(fileId)).thenReturn(URL);
            when(attachmentClient.sendAttachment(any(), any(), any(), any()))
                    .thenThrow(new ChannelDeliveryUnknownException(new IOException("read timed out")));

            consumer.handle(messageId);

            verify(queue).markUncertain(photo);
            verify(queue, never()).requeue(any(), any());
            verify(queue, never()).fail(any(), any());
            verify(files, never()).delete(any(), any());
        }

        @Test
        void anUnexpectedErrorIsUncertainToo() {
            claimed(text);
            textChannel();
            when(client.send(any(), any(), any())).thenThrow(new IllegalStateException("bug"));

            consumer.handle(messageId);

            verify(queue).markUncertain(text);
            verify(queue, never()).requeue(any(), any());
        }

        @Test
        void aMetaCallIsNeverMadeTwiceForOneClaim() {
            claimed(text);
            textChannel();
            when(client.send(any(), any(), any()))
                    .thenThrow(new ChannelDeliveryUnknownException(new IOException("x")));

            consumer.handle(messageId);

            verify(client).send(eq(thread), eq("hello"), any());
        }
    }

    @Nested
    class BrokerEntryPoint {
        @Test
        void aMessageThatIsNotAnIdIsDroppedWithoutAnError() {
            assertDoesNotThrow(() -> consumer.onMessage("not-a-uuid"));

            verifyNoInteractions(queue);
        }

        @Test
        void aDatabaseFailureIsSwallowedSoTheBrokerNeverRedeliversInALoop() {
            when(queue.claim(messageId, TestClock.NOW)).thenThrow(new IllegalStateException("database down"));

            assertDoesNotThrow(() -> consumer.onMessage(messageId.toString()));
        }

        @Test
        void aResultThatCouldNotBeStoredIsMarkedUncertainAndNeverRequeued() {
            claimed(text);
            textChannel();
            when(client.send(any(), any(), any())).thenReturn("mid.1");
            when(queue.markSent(text, "mid.1")).thenThrow(new IllegalStateException("database error"));

            assertDoesNotThrow(() -> consumer.onMessage(messageId.toString()));

            verify(queue, never()).requeue(any(), any());
            verify(queue).markUncertain(text);
        }
    }
}
