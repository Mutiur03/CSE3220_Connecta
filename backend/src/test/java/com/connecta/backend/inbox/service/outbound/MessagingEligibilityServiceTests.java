package com.connecta.backend.inbox.service.outbound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.HumanAgentProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.meta.service.channel.exception.MessagingWindowClosedException;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MessagingEligibilityServiceTests {
    private static final Instant NOW = TestClock.NOW;
    private static final Duration ONE_SECOND = Duration.ofSeconds(1);
    private static final Duration DAY = Duration.ofHours(24);
    private static final Duration WEEK = Duration.ofDays(7);

    @Mock
    MessageRepository messages;

    private final UUID organizationId = UUID.randomUUID();
    private final UUID conversationId = UUID.randomUUID();

    private Conversation conversation(Channel channel) {
        Organization organization = new Organization("Acme", "acme");
        TestUsers.set(organization, "id", organizationId);
        Conversation conversation = new Conversation(organization, channel, "thread-1");
        TestUsers.set(conversation, "id", conversationId);
        return conversation;
    }

    private MessagingEligibilityService service(boolean messengerApproved, boolean instagramApproved) {
        return new MessagingEligibilityService(messages,
                new HumanAgentProperties(messengerApproved, instagramApproved), TestClock.FIXED);
    }

    private MessagingEligibilityService approved(boolean approved) {
        return service(approved, approved);
    }

    private void customerWrote(Duration ago) {
        when(messages.findLatestSentAt(organizationId, conversationId, MessageDirection.INBOUND))
                .thenReturn(Optional.of(NOW.minus(ago)));
    }

    private void customerNeverWrote() {
        when(messages.findLatestSentAt(organizationId, conversationId, MessageDirection.INBOUND))
                .thenReturn(Optional.empty());
    }

    @Nested
    class Standard {
        @ParameterizedTest
        @EnumSource(Channel.class)
        void aMessageJustNowIsStandardAndTheWindowEnds24hLater(Channel channel) {
            customerWrote(Duration.ZERO);

            ReplyWindow window = approved(false).evaluate(conversation(channel));

            assertEquals(new ReplyWindow(ReplyEligibility.STANDARD, NOW.plus(DAY)), window);
        }

        @ParameterizedTest
        @EnumSource(Channel.class)
        void exactly24hAgoIsStillStandardWithTheFlagOff(Channel channel) {
            customerWrote(DAY);

            ReplyWindow window = approved(false).evaluate(conversation(channel));

            assertEquals(new ReplyWindow(ReplyEligibility.STANDARD, NOW), window);
        }

        @ParameterizedTest
        @EnumSource(Channel.class)
        void exactly24hAgoIsStandardNotHumanAgentWithTheFlagOn(Channel channel) {
            customerWrote(DAY);

            assertEquals(ReplyEligibility.STANDARD, approved(true).evaluate(conversation(channel)).eligibility());
        }
    }

    @Nested
    class HumanAgent {
        @ParameterizedTest
        @EnumSource(Channel.class)
        void justPast24hWithTheFlagOnIsHumanAgentUntil7Days(Channel channel) {
            Duration ago = DAY.plus(ONE_SECOND);
            customerWrote(ago);

            ReplyWindow window = approved(true).evaluate(conversation(channel));

            assertEquals(new ReplyWindow(ReplyEligibility.HUMAN_AGENT, NOW.minus(ago).plus(WEEK)), window);
        }

        @ParameterizedTest
        @EnumSource(Channel.class)
        void exactly7DaysAgoWithTheFlagOnIsStillHumanAgent(Channel channel) {
            customerWrote(WEEK);

            ReplyWindow window = approved(true).evaluate(conversation(channel));

            assertEquals(new ReplyWindow(ReplyEligibility.HUMAN_AGENT, NOW), window);
        }

        @Test
        void messengerApprovalDoesNotOpenInstagram() {
            customerWrote(Duration.ofDays(2));
            MessagingEligibilityService messengerOnly = service(true, false);

            assertEquals(ReplyEligibility.HUMAN_AGENT,
                    messengerOnly.evaluate(conversation(Channel.MESSENGER)).eligibility());
            assertEquals(ReplyEligibility.CLOSED,
                    messengerOnly.evaluate(conversation(Channel.INSTAGRAM)).eligibility());
        }

        @Test
        void instagramApprovalDoesNotOpenMessenger() {
            customerWrote(Duration.ofDays(2));
            MessagingEligibilityService instagramOnly = service(false, true);

            assertEquals(ReplyEligibility.HUMAN_AGENT,
                    instagramOnly.evaluate(conversation(Channel.INSTAGRAM)).eligibility());
            assertEquals(ReplyEligibility.CLOSED,
                    instagramOnly.evaluate(conversation(Channel.MESSENGER)).eligibility());
        }
    }

    @Nested
    class Closed {
        @ParameterizedTest
        @EnumSource(Channel.class)
        void justPast24hWithTheFlagOffIsClosedSoTheTagIsNeverUsed(Channel channel) {
            customerWrote(DAY.plus(ONE_SECOND));

            ReplyWindow window = approved(false).evaluate(conversation(channel));

            assertEquals(ReplyEligibility.CLOSED, window.eligibility());
            assertNull(window.endsAt());
        }

        @ParameterizedTest
        @EnumSource(Channel.class)
        void justPast7DaysWithTheFlagOnIsClosed(Channel channel) {
            customerWrote(WEEK.plus(ONE_SECOND));

            ReplyWindow window = approved(true).evaluate(conversation(channel));

            assertEquals(ReplyEligibility.CLOSED, window.eligibility());
            assertNull(window.endsAt());
        }

        @ParameterizedTest
        @EnumSource(Channel.class)
        void aCustomerWhoNeverWroteHasNoWindow(Channel channel) {
            customerNeverWrote();

            ReplyWindow window = approved(true).evaluate(conversation(channel));

            assertEquals(ReplyEligibility.NO_CUSTOMER_MESSAGE, window.eligibility());
            assertNull(window.endsAt());
        }
    }

    @Nested
    class RequireReplyAllowed {
        @Test
        void returnsStandardInsideTheWindow() {
            customerWrote(Duration.ofHours(1));

            assertEquals(ReplyEligibility.STANDARD,
                    approved(false).requireReplyAllowed(conversation(Channel.MESSENGER)));
        }

        @Test
        void returnsHumanAgentWhenApproved() {
            customerWrote(Duration.ofDays(3));

            assertEquals(ReplyEligibility.HUMAN_AGENT,
                    approved(true).requireReplyAllowed(conversation(Channel.INSTAGRAM)));
        }

        @Test
        void aClosedWindowIsRefusedWithAClearReason() {
            customerWrote(Duration.ofDays(3));

            MessagingWindowClosedException refused = assertThrows(MessagingWindowClosedException.class,
                    () -> approved(false).requireReplyAllowed(conversation(Channel.MESSENGER)));

            assertTrue(refused.getMessage().contains("too long ago"));
        }

        @Test
        void aCustomerWhoNeverWroteIsRefusedWithAClearReason() {
            customerNeverWrote();

            MessagingWindowClosedException refused = assertThrows(MessagingWindowClosedException.class,
                    () -> approved(true).requireReplyAllowed(conversation(Channel.INSTAGRAM)));

            assertTrue(refused.getMessage().contains("has not written yet"));
        }
    }
}
