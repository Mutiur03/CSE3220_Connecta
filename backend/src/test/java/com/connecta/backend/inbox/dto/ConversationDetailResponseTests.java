package com.connecta.backend.inbox.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.ChannelHealth;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestUsers;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ConversationDetailResponseTests {

    private final Organization organization = new Organization("Acme", "acme");
    private final Conversation conversation = new Conversation(organization, Channel.INSTAGRAM, "igsid-1");

    ConversationDetailResponseTests() {
        TestUsers.set(organization, "id", UUID.randomUUID());
        TestUsers.set(conversation, "id", UUID.randomUUID());
    }

    @Nested
    class From {

        @Test
        void carriesTheReplyEligibilityAndWhenItsWindowEnds() {
            Instant endsAt = Instant.parse("2026-12-01T10:00:00Z");

            ConversationDetailResponse detail = ConversationDetailResponse.from(conversation, List.of(),
                    ReplyEligibility.HUMAN_AGENT, endsAt, ChannelHealth.OK);

            assertEquals(conversation.getId(), detail.id());
            assertEquals(ReplyEligibility.HUMAN_AGENT, detail.replyEligibility());
            assertEquals(endsAt, detail.replyWindowEndsAt());
        }

        @Test
        void aRefusedReplyHasNoWindowEnd() {
            ConversationDetailResponse detail = ConversationDetailResponse.from(conversation, List.of(),
                    ReplyEligibility.NO_CUSTOMER_MESSAGE, null, ChannelHealth.OK);

            assertEquals(ReplyEligibility.NO_CUSTOMER_MESSAGE, detail.replyEligibility());
            assertNull(detail.replyWindowEndsAt());
        }

        @Test
        void carriesTheChannelHealth() {
            ConversationDetailResponse detail = ConversationDetailResponse.from(conversation, List.of(),
                    ReplyEligibility.STANDARD, null, ChannelHealth.RECONNECT_NEEDED);

            assertEquals(ChannelHealth.RECONNECT_NEEDED, detail.channelHealth());
        }
    }
}
