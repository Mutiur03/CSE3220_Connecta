package com.connecta.backend.inbox.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.MessageAttachment;
import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.repository.ConversationParticipantRepository;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageAttachmentRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.inbox.repository.ParticipantRepository;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.service.NormalizedMessage;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.repository.MembershipRepository;
import com.connecta.backend.org.repository.OrganizationRepository;
import com.connecta.backend.support.InboxFixtures;
import com.connecta.backend.support.RandomJwtSecret;
import com.connecta.backend.support.SharedPostgres;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.repository.RoleRepository;
import com.connecta.backend.user.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;

/**
 * The outbound queue's state on real PostgreSQL: the atomic claim (one winner even under concurrency, never a reply
 * that is not due, never ahead of an earlier unsent reply of its conversation), each forward-only transition, the
 * sweeper's queries, and the echo reconciling a SENDING or UNCERTAIN reply. Every reply here is dated in its own
 * year long before any other test's, so the sweeper queries (which look across the table) only see their own rows.
 * Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false"})
@Import(TestClock.class)
@ContextConfiguration(initializers = RandomJwtSecret.class)
class OutboundMessageQueueIntegrationTests extends SharedPostgres {

    private static final long WAIT_SECONDS = 20;
    private static final int LIMIT = 1000;

    @Autowired
    OutboundMessageQueue queue;

    @Autowired
    IncomingMessageService incoming;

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

    private User agent;
    private Organization acme;

    private Conversation conversation(Instant lastCustomerMessage) {
        InboxFixtures fixtures = new InboxFixtures(users, roles, organizations, memberships, participants,
                conversations, links, messages);
        agent = fixtures.user(Roles.AGENT);
        acme = fixtures.organization("Acme");
        fixtures.join(acme, agent, Roles.AGENT);
        return fixtures.conversation(acme, Channel.MESSENGER, "Ann", "Hi", lastCustomerMessage);
    }

    private Message queued(Conversation conversation, String body, Instant sentAt) {
        return messages.saveAndFlush(Message.queuedOutbound(conversation, agent, body, sentAt));
    }

    private Message reload(UUID id) {
        return messages.findById(id).orElseThrow();
    }

    private static Instant at(String iso) {
        return Instant.parse(iso);
    }

    @Nested
    class Claim {

        @Test
        void theFirstClaimWinsAndSecondGetsNothing() {
            Instant sentAt = at("2001-01-01T00:00:00Z");
            Message reply = queued(conversation(sentAt), "hello", sentAt);
            Instant now = sentAt.plusSeconds(1);

            OutboundJob job = queue.claim(reply.getId(), now).orElseThrow();

            assertEquals("hello", job.text());
            assertEquals(1, job.attempt());
            assertTrue(queue.claim(reply.getId(), now).isEmpty());
            Message stored = reload(reply.getId());
            assertEquals(MessageStatus.SENDING, stored.getStatus());
            assertEquals(1, stored.getAttempts());
            assertEquals(now, stored.getLastAttemptAt());
            assertNull(stored.getNextAttemptAt());
        }

        @Test
        void twoConsumersClaimingTogetherExactlyOneWins() throws Exception {
            Instant sentAt = at("2001-02-01T00:00:00Z");
            Message reply = queued(conversation(sentAt), "hello", sentAt);
            CountDownLatch start = new CountDownLatch(1);
            List<CompletableFuture<Optional<OutboundJob>>> claims = java.util.stream.IntStream.range(0, 8)
                    .mapToObj(i -> CompletableFuture.supplyAsync(() -> {
                        await(start);
                        return queue.claim(reply.getId(), sentAt.plusSeconds(1));
                    })).toList();
            start.countDown();

            long winners = 0;
            for (CompletableFuture<Optional<OutboundJob>> claim : claims) {
                winners += claim.get(WAIT_SECONDS, TimeUnit.SECONDS).isPresent() ? 1 : 0;
            }

            assertEquals(1, winners);
            assertEquals(1, reload(reply.getId()).getAttempts());
        }

        @Test
        void aReplyNotDueYetIsNotClaimed() {
            Instant sentAt = at("2001-03-01T00:00:00Z");
            Message reply = queued(conversation(sentAt), "hello", sentAt);
            queue.claim(reply.getId(), sentAt);
            queue.requeue(new OutboundJob(reply.getId(), acme.getId(), reply.getConversation().getId(), "hello", 1,
                    null, null), sentAt.plus(Duration.ofMinutes(5)));

            assertTrue(queue.claim(reply.getId(), sentAt.plus(Duration.ofMinutes(4))).isEmpty());
            assertEquals(2, queue.claim(reply.getId(), sentAt.plus(Duration.ofMinutes(5))).orElseThrow().attempt());
        }

        @Test
        void aReplyThatIsNotQueuedIsNeverClaimed() {
            Instant sentAt = at("2001-04-01T00:00:00Z");
            Message reply = queued(conversation(sentAt), "hello", sentAt);
            OutboundJob job = queue.claim(reply.getId(), sentAt).orElseThrow();
            queue.markUncertain(job);

            assertTrue(queue.claim(reply.getId(), sentAt.plusSeconds(1)).isEmpty());
        }
    }

    @Nested
    class Ordering {

        @Test
        void aLaterReplyWaitsForTheEarlierOneOfTheSameConversationUntilItIsNoLongerUnsent() {
            Instant first = at("2002-01-01T00:00:00Z");
            Conversation thread = conversation(first);
            Message a = queued(thread, "first", first);
            Message b = queued(thread, "second", first.plusSeconds(1));
            Instant now = first.plusSeconds(10);

            assertTrue(queue.claim(b.getId(), now).isEmpty());
            OutboundJob jobA = queue.claim(a.getId(), now).orElseThrow();
            assertTrue(queue.claim(b.getId(), now).isEmpty(), "A is still SENDING");

            queue.markSent(jobA, "mid.a");

            assertTrue(queue.claim(b.getId(), now).isPresent());
        }

        @Test
        void aThrottledEarlierReplyHoldsTheLaterOneBackWhileItWaitsToBeRetried() {
            Instant first = at("2002-02-01T00:00:00Z");
            Conversation thread = conversation(first);
            Message a = queued(thread, "first", first);
            Message b = queued(thread, "second", first.plusSeconds(1));
            OutboundJob jobA = queue.claim(a.getId(), first.plusSeconds(10)).orElseThrow();
            queue.requeue(jobA, first.plus(Duration.ofMinutes(5)));

            assertTrue(queue.claim(b.getId(), first.plusSeconds(20)).isEmpty());
            assertTrue(queue.claim(a.getId(), first.plus(Duration.ofMinutes(5))).isPresent());
        }

        @Test
        void anUncertainEarlierReplyDoesNotBlockTheNextOne() {
            Instant first = at("2002-03-01T00:00:00Z");
            Conversation thread = conversation(first);
            Message a = queued(thread, "first", first);
            Message b = queued(thread, "second", first.plusSeconds(1));
            OutboundJob jobA = queue.claim(a.getId(), first.plusSeconds(10)).orElseThrow();
            queue.markUncertain(jobA);

            assertTrue(queue.claim(b.getId(), first.plusSeconds(20)).isPresent());
        }

        @Test
        void aFailedEarlierReplyDoesNotBlockTheNextOne() {
            Instant first = at("2002-04-01T00:00:00Z");
            Conversation thread = conversation(first);
            Message a = queued(thread, "first", first);
            Message b = queued(thread, "second", first.plusSeconds(1));
            OutboundJob jobA = queue.claim(a.getId(), first.plusSeconds(10)).orElseThrow();
            queue.fail(jobA, MessageFailureReason.WINDOW_CLOSED);

            assertTrue(queue.claim(b.getId(), first.plusSeconds(20)).isPresent());
        }

        @Test
        void anotherConversationIsNeverHeldBack() {
            Instant first = at("2002-05-01T00:00:00Z");
            Message a = queued(conversation(first), "first", first);
            Message other = queued(conversation(first), "other", first.plusSeconds(1));

            assertTrue(queue.claim(other.getId(), first.plusSeconds(10)).isPresent());
            assertTrue(queue.claim(a.getId(), first.plusSeconds(10)).isPresent());
        }
    }

    @Nested
    class Transitions {

        @Test
        void markSentStoresMetasIdOnceAndALaterCallChangesNothing() {
            Instant sentAt = at("2003-01-01T00:00:00Z");
            Message reply = queued(conversation(sentAt), "hello", sentAt);
            OutboundJob job = queue.claim(reply.getId(), sentAt).orElseThrow();

            assertTrue(queue.markSent(job, "mid.1"));
            assertFalse(queue.markSent(job, "mid.other"));

            Message stored = reload(reply.getId());
            assertEquals(MessageStatus.SENT, stored.getStatus());
            assertEquals("mid.1", stored.getExternalMessageId());
        }

        @Test
        void aReplyThatIsNotSendingCannotBeMarkedSentFailedOrUncertain() {
            Instant sentAt = at("2003-02-01T00:00:00Z");
            Message reply = queued(conversation(sentAt), "hello", sentAt);
            OutboundJob job = new OutboundJob(reply.getId(), acme.getId(), reply.getConversation().getId(), "hello",
                    1, null, null);

            assertFalse(queue.markSent(job, "mid.1"));
            assertFalse(queue.fail(job, MessageFailureReason.SEND_FAILED));
            assertFalse(queue.markUncertain(job));
            assertEquals(MessageStatus.QUEUED, reload(reply.getId()).getStatus());
        }

        @Test
        void requeueGoesBackToQueuedWithTheNewDueTimeAndKeepsTheAttemptCount() {
            Instant sentAt = at("2003-03-01T00:00:00Z");
            Message reply = queued(conversation(sentAt), "hello", sentAt);
            OutboundJob job = queue.claim(reply.getId(), sentAt).orElseThrow();
            Instant due = sentAt.plus(Duration.ofMinutes(2));

            assertTrue(queue.requeue(job, due));

            Message stored = reload(reply.getId());
            assertEquals(MessageStatus.QUEUED, stored.getStatus());
            assertEquals(due, stored.getNextAttemptAt());
            assertEquals(1, stored.getAttempts());
        }

        @Test
        void failStoresTheReasonAndRemovesTheAttachmentRow() {
            Instant sentAt = at("2003-04-01T00:00:00Z");
            Message reply = queued(conversation(sentAt), "[Photo]", sentAt);
            MessageAttachment file = new MessageAttachment(reply, AttachmentKind.IMAGE, "https://x/f", "a.png",
                    "image/png");
            attachments.saveAndFlush(file);
            OutboundJob job = queue.claim(reply.getId(), sentAt).orElseThrow();
            assertEquals(AttachmentKind.IMAGE, job.attachmentKind());

            assertTrue(queue.fail(job, MessageFailureReason.TOKEN_INVALID));

            Message stored = reload(reply.getId());
            assertEquals(MessageStatus.FAILED, stored.getStatus());
            assertEquals(MessageFailureReason.TOKEN_INVALID, stored.getFailureReason());
            assertTrue(attachments.findByMessage(acme.getId(), List.of(reply.getId())).isEmpty());
        }

        @Test
        void markUncertainKeepsTheReplyWithoutAMetaIdForTheEchoToConfirm() {
            Instant sentAt = at("2003-05-01T00:00:00Z");
            Message reply = queued(conversation(sentAt), "hello", sentAt);
            OutboundJob job = queue.claim(reply.getId(), sentAt).orElseThrow();

            assertTrue(queue.markUncertain(job));

            Message stored = reload(reply.getId());
            assertEquals(MessageStatus.UNCERTAIN, stored.getStatus());
            assertNull(stored.getExternalMessageId());
        }
    }

    @Nested
    class SweeperQueries {

        @Test
        void staleQueuedListsOnlyTheFirstUnsentReplyOfAConversationAndCarriesItsConversation() {
            Instant base = at("2004-01-01T00:00:00Z");
            Conversation thread = conversation(base);
            Message first = queued(thread, "first", base);
            Message second = queued(thread, "second", base.plusSeconds(5));
            Message third = queued(thread, "third", base.plusSeconds(6));

            List<OutboundMessageQueue.QueuedReply> stale = queue.staleQueued(base.plusSeconds(30), LIMIT);

            List<UUID> mine = List.of(first.getId(), second.getId(), third.getId());
            assertEquals(List.of(first.getId()), ids(stale).stream().filter(mine::contains).toList());
            assertEquals(thread.getId(), stale.stream().filter(r -> r.messageId().equals(first.getId())).findFirst()
                    .orElseThrow().conversationId());
        }

        @Test
        void staleQueuedListsNothingForAConversationWhoseFirstReplyIsNotDueYet() {
            Instant base = at("2004-01-02T00:00:00Z");
            Conversation thread = conversation(base);
            Message waiting = queued(thread, "waiting for its retry", base);
            Message older = queued(thread, "older", base.plusSeconds(5));
            Message newer = queued(thread, "newer", base.plusSeconds(6));
            OutboundJob job = queue.claim(waiting.getId(), base.plusSeconds(7)).orElseThrow();
            queue.requeue(job, base.plus(Duration.ofDays(1)));

            List<UUID> stale = ids(queue.staleQueued(base.plusSeconds(30), LIMIT));

            assertFalse(stale.contains(waiting.getId()));
            assertFalse(stale.contains(older.getId()), "behind a retry that is not due: only a skipped publish");
            assertFalse(stale.contains(newer.getId()));
        }

        @Test
        void staleQueuedListsNothingForAConversationWhoseFirstReplyIsBeingSent() {
            Instant base = at("2004-01-03T00:00:00Z");
            Conversation thread = conversation(base);
            Message sending = queued(thread, "being sent", base);
            Message behind = queued(thread, "behind", base.plusSeconds(5));
            queue.claim(sending.getId(), base.plusSeconds(6)).orElseThrow();

            List<UUID> stale = ids(queue.staleQueued(base.plusSeconds(60), LIMIT));

            assertFalse(stale.contains(sending.getId()));
            assertFalse(stale.contains(behind.getId()));
        }

        @Test
        void staleQueuedListsTheFirstReplyOfEveryConversationOldestFirst() {
            Instant base = at("2004-01-04T00:00:00Z");
            Conversation one = conversation(base);
            Message oneFirst = queued(one, "one first", base.plusSeconds(1));
            Message oneSecond = queued(one, "one second", base.plusSeconds(2));
            Conversation two = conversation(base);
            Message twoFirst = queued(two, "two first", base);
            Message twoSecond = queued(two, "two second", base.plusSeconds(3));

            List<UUID> stale = ids(queue.staleQueued(base.plusSeconds(60), LIMIT));

            List<UUID> mine = List.of(oneFirst.getId(), oneSecond.getId(), twoFirst.getId(), twoSecond.getId());
            assertEquals(List.of(twoFirst.getId(), oneFirst.getId()), stale.stream().filter(mine::contains).toList());
        }

        @Test
        void theReplyBehindAFinishedOneBecomesTheFirstAndIsListed() {
            Instant base = at("2004-01-05T00:00:00Z");
            Conversation thread = conversation(base);
            Message first = queued(thread, "first", base);
            Message second = queued(thread, "second", base.plusSeconds(5));
            OutboundJob job = queue.claim(first.getId(), base.plusSeconds(6)).orElseThrow();
            assertFalse(ids(queue.staleQueued(base.plusSeconds(60), LIMIT)).contains(second.getId()));

            assertTrue(queue.markSent(job, "mid.first"));

            assertTrue(ids(queue.staleQueued(base.plusSeconds(60), LIMIT)).contains(second.getId()));
        }

        @Test
        void nextDueIsTheFirstUnsentReplyOnlyWhileItIsQueuedAndDue() {
            Instant base = at("2004-01-06T00:00:00Z");
            Conversation thread = conversation(base);
            Message first = queued(thread, "first", base);
            Message second = queued(thread, "second", base.plusSeconds(5));
            UUID conversationId = thread.getId();
            assertEquals(first.getId(), queue.nextDue(conversationId, base.plusSeconds(10)).orElseThrow().messageId());

            OutboundJob job = queue.claim(first.getId(), base.plusSeconds(10)).orElseThrow();
            assertTrue(queue.nextDue(conversationId, base.plusSeconds(10)).isEmpty(), "first is being sent");

            queue.requeue(job, base.plusSeconds(100));
            assertTrue(queue.nextDue(conversationId, base.plusSeconds(50)).isEmpty(), "first waits for its retry");
            assertEquals(first.getId(), queue.nextDue(conversationId, base.plusSeconds(100)).orElseThrow().messageId());

            OutboundJob again = queue.claim(first.getId(), base.plusSeconds(100)).orElseThrow();
            assertTrue(queue.markSent(again, "mid.first"));
            assertEquals(second.getId(), queue.nextDue(conversationId, base.plusSeconds(100)).orElseThrow().messageId());
        }

        @Test
        void touchingAReplyKeepsItOutOfTheNextSweepUntilItIsStaleAgain() {
            Instant base = at("2004-02-01T00:00:00Z");
            Message reply = queued(conversation(base), "hello", base);
            Instant cutoff = base.plusSeconds(30);
            assertTrue(ids(queue.staleQueued(cutoff, LIMIT)).contains(reply.getId()));

            queue.touch(List.of(reply.getId()), base.plusSeconds(40));

            assertFalse(ids(queue.staleQueued(cutoff, LIMIT)).contains(reply.getId()));
            assertTrue(ids(queue.staleQueued(base.plusSeconds(41), LIMIT)).contains(reply.getId()));
        }

        @Test
        void aReplyStuckInSendingBecomesUncertainAndNeverQueuedAgain() {
            Instant base = at("2004-03-01T00:00:00Z");
            Message reply = queued(conversation(base), "hello", base);
            queue.claim(reply.getId(), base).orElseThrow();

            int expired = queue.expireStuck(base.plusSeconds(1), LIMIT);

            assertTrue(expired >= 1);
            assertEquals(MessageStatus.UNCERTAIN, reload(reply.getId()).getStatus());
            assertFalse(ids(queue.staleQueued(base.plusSeconds(60), LIMIT)).contains(reply.getId()));
        }

        @Test
        void aReplyClaimedRecentlyIsLeftAlone() {
            Instant base = at("2004-04-01T00:00:00Z");
            Message reply = queued(conversation(base), "hello", base);
            queue.claim(reply.getId(), base.plusSeconds(100)).orElseThrow();

            queue.expireStuck(base.plusSeconds(50), LIMIT);

            assertEquals(MessageStatus.SENDING, reload(reply.getId()).getStatus());
        }

        private List<UUID> ids(List<OutboundMessageQueue.QueuedReply> replies) {
            return replies.stream().map(OutboundMessageQueue.QueuedReply::messageId).toList();
        }
    }

    @Nested
    class EchoReconciliation {

        private NormalizedMessage echo(Conversation thread, String text, String mid) {
            return new NormalizedMessage(WebhookObject.PAGE, mid, thread.getExternalThreadId(),
                    NormalizedMessage.Direction.OUTBOUND, text, TestClock.NOW, List.of());
        }

        @Test
        void theEchoConfirmsAnUncertainReplyInsteadOfAddingASecondMessage() {
            Conversation thread = conversation(TestClock.NOW);
            Message reply = queued(thread, "maybe", TestClock.NOW);
            OutboundJob job = queue.claim(reply.getId(), TestClock.NOW).orElseThrow();
            queue.markUncertain(job);

            incoming.receive(new MetaConnectedPage(acme, "page-1"), echo(thread, "maybe", "mid.echo.1"));

            Message confirmed = reload(reply.getId());
            assertEquals(MessageStatus.SENT, confirmed.getStatus());
            assertEquals("mid.echo.1", confirmed.getExternalMessageId());
            assertEquals(1, messages.findByConversationIdAndOrganizationId(thread.getId(), acme.getId(),
                    org.springframework.data.domain.Pageable.unpaged()).getContent().stream()
                    .filter(m -> m.getBody().equals("maybe")).count());
        }

        @Test
        void theEchoArrivingWhileTheReplyIsStillSendingConfirmsItAndTheConsumersLateResultChangesNothing() {
            Conversation thread = conversation(TestClock.NOW);
            Message reply = queued(thread, "racing", TestClock.NOW);
            OutboundJob job = queue.claim(reply.getId(), TestClock.NOW).orElseThrow();

            incoming.receive(new MetaConnectedPage(acme, "page-1"), echo(thread, "racing", "mid.echo.2"));

            assertFalse(queue.markSent(job, "mid.echo.2"));
            Message confirmed = reload(reply.getId());
            assertEquals(MessageStatus.SENT, confirmed.getStatus());
            assertEquals("mid.echo.2", confirmed.getExternalMessageId());
        }

        @Test
        void aReplyStillQueuedIsNeverConfirmedByAnEchoOfTheSameText() {
            Conversation thread = conversation(TestClock.NOW);
            Message reply = queued(thread, "waiting", TestClock.NOW);

            incoming.receive(new MetaConnectedPage(acme, "page-1"), echo(thread, "waiting", "mid.echo.3"));

            assertEquals(MessageStatus.QUEUED, reload(reply.getId()).getStatus());
            assertNull(reload(reply.getId()).getExternalMessageId());
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
