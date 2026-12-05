package com.connecta.backend.meta.service.channel;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import static com.connecta.backend.inbox.domain.ReplyEligibility.STANDARD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import com.connecta.backend.support.TestUsers;
import java.util.Optional;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.meta.repository.MetaConnectedPageRepository;
import com.connecta.backend.org.domain.Organization;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import com.connecta.backend.meta.service.history.exception.ConversationNotLinkedException;
import com.connecta.backend.meta.service.channel.exception.MessagingWindowClosedException;
import com.connecta.backend.meta.service.channel.exception.ChannelNotConnectedException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.channel.exception.ChannelSendFailedException;
import com.connecta.backend.meta.service.channel.exception.ChannelThrottledException;
import com.connecta.backend.meta.service.webhook.MessagingMetrics;
import com.connecta.backend.meta.service.oauth.MetaTokenStore;
import com.connecta.backend.meta.service.oauth.TokenCipher;
import com.connecta.backend.meta.service.graph.MeterCounts;

class MessengerChannelClientTests {
    private static final String KEY = "dGVzdC1vbmx5LW1ldGEtdG9rZW4ta2V5LTAwMDAwMDE=";
    private static final String URL = "https://graph.facebook.com/v27.0/me/messages";

    private final UUID organizationId = UUID.randomUUID();
    private final Organization organization = new Organization("Acme", "acme");
    private Conversation thread;
    private MetaConnectedPageRepository pages;
    private TokenCipher cipher;
    private MockRestServiceServer server;
    private MessengerChannelClient client;
    private MetaTokenStore tokens;
    private MetaConnectedPage page;
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @BeforeEach
    void setUp() {
        pages = mock(MetaConnectedPageRepository.class);
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        MetaProperties properties = new MetaProperties("app", "secret", "v27.0", "config", "https://x", KEY);
        cipher = new TokenCipher(properties);
        TestUsers.set(organization, "id", organizationId);
        page = new MetaConnectedPage(organization, "page-1");
        page.replace("Page", cipher.encrypt("page-token"), null, Instant.EPOCH);
        TestUsers.set(page, "id", UUID.randomUUID());
        when(pages.findByOrganizationId(any(UUID.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(page)));
        tokens = mock(MetaTokenStore.class);
        client = new MessengerChannelClient(pages, cipher, tokens, properties, builder, new MessagingMetrics(meters));
        thread = new Conversation(organization, Channel.MESSENGER, "psid-1");
    }

    @Test
    void postsTheTextToTheSendApiWithThePageTokenAndReturnsTheMessageId() {
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer page-token"))
                .andExpect(jsonPath("$.recipient.id").value("psid-1"))
                .andExpect(jsonPath("$.message.text").value("hello"))
                .andRespond(withSuccess("{\"recipient_id\":\"psid-1\",\"message_id\":\"mid.1\"}",
                        MediaType.APPLICATION_JSON));

        assertEquals("mid.1", client.send(thread, "hello", STANDARD));
        server.verify();
    }

    @Test
    void theSendRequestCarriesNoAccessTokenInTheUrl() {
        server.expect(request -> assertNull(request.getURI().getRawQuery()))
                .andExpect(header("Authorization", "Bearer page-token"))
                .andRespond(withSuccess("{\"message_id\":\"mid.1\"}", MediaType.APPLICATION_JSON));

        client.send(thread, "hello", STANDARD);

        server.verify();
    }

    @Test
    void noConnectedPageIsNotConnected() {
        when(pages.findByOrganizationId(any(UUID.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        assertThrows(ChannelNotConnectedException.class, () -> client.send(thread, "hello", STANDARD));
    }

    @Test
    void anOutsideTheWindowErrorIsAClosedWindow() {
        server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"x\",\"code\":10,\"error_subcode\":2018278}}"));

        assertThrows(MessagingWindowClosedException.class, () -> client.send(thread, "hello", STANDARD));
    }

    @Test
    void anyOtherGraphErrorIsASendFailure() {
        server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"x\",\"code\":100}}"));

        assertThrows(ChannelSendFailedException.class, () -> client.send(thread, "hello", STANDARD));
    }

    @Test
    void aRateLimitIsAThrottleCarryingMetasRegainTimeAndIsSentOnce() {
        server.expect(ExpectedCount.once(), requestTo(URL)).andRespond(withBadRequest()
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Business-Use-Case-Usage",
                        "{\"page-1\":[{\"type\":\"messenger\",\"call_count\":100,\"estimated_time_to_regain_access\":7}]}")
                .body("{\"error\":{\"message\":\"x\",\"code\":80006}}"));

        ChannelThrottledException thrown = assertThrows(ChannelThrottledException.class,
                () -> client.send(thread, "hello", STANDARD));

        assertEquals(Optional.of(Duration.ofMinutes(7)), thrown.retryAfter());
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {4, 17, 32, 613, 80001})
    void everyThrottleCodeIsAThrottle(int code) {
        server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"x\",\"code\":" + code + "}}"));

        ChannelThrottledException thrown = assertThrows(ChannelThrottledException.class,
                () -> client.send(thread, "hello", STANDARD));

        assertEquals(Optional.empty(), thrown.retryAfter());
    }

    @Test
    void aServerErrorWithoutABodyIsASendFailure() {
        server.expect(requestTo(URL)).andRespond(withServerError());

        assertThrows(ChannelSendFailedException.class, () -> client.send(thread, "hello", STANDARD));
    }

    @Test
    void aResponseWithoutAMessageIdIsASendFailure() {
        server.expect(requestTo(URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThrows(ChannelSendFailedException.class, () -> client.send(thread, "hello", STANDARD));
    }

    @Nested
    class ConversationAccount {
        private MetaConnectedPage pageWithToken(String pageId, String token) {
            MetaConnectedPage page = new MetaConnectedPage(organization, pageId);
            page.replace("Page " + pageId, cipher.encrypt(token), null, Instant.EPOCH);
            TestUsers.set(page, "id", UUID.randomUUID());
            return page;
        }

        private void respondOkTo(String token) {
            server.expect(requestTo(URL))
                    .andExpect(header("Authorization", "Bearer " + token))
                    .andRespond(withSuccess("{\"message_id\":\"mid.2\"}", MediaType.APPLICATION_JSON));
        }

        @Test
        void sendsWithTheTokenOfThePageTheConversationBelongsToEvenWhenTheOrganizationHasTwo() {
            MetaConnectedPage second = pageWithToken("page-2", "second-token");
            thread.linkToPage(second);
            when(pages.findByIdAndOrganizationId(second.getId(), organizationId)).thenReturn(Optional.of(second));
            respondOkTo("second-token");

            assertEquals("mid.2", client.send(thread, "hello", STANDARD));
            server.verify();
        }

        @Test
        void aLinkedPageThatIsGoneIsNotConnected() {
            MetaConnectedPage removed = pageWithToken("page-3", "gone-token");
            thread.linkToPage(removed);
            when(pages.findByIdAndOrganizationId(removed.getId(), organizationId)).thenReturn(Optional.empty());

            assertThrows(ChannelNotConnectedException.class, () -> client.send(thread, "hello", STANDARD));
        }

        @Test
        void anUnlinkedConversationFallsBackToTheOnlyPage() {
            respondOkTo("page-token");

            assertEquals("mid.2", client.send(thread, "hello", STANDARD));
        }

        @Test
        void anUnlinkedConversationOfAnOrganizationWithSeveralPagesIsRefused() {
            when(pages.findByOrganizationId(any(UUID.class), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(pageWithToken("a", "t1"), pageWithToken("b", "t2"))));

            assertThrows(ConversationNotLinkedException.class, () -> client.send(thread, "hello", STANDARD));
        }
    }

    @Nested
    class Attachments {
        private static final String FILE_URL = "https://api.example.com/api/files/1";

        @Test
        void supportsEveryMediaKindButNotALink() {
            for (AttachmentKind kind : AttachmentKind.values()) {
                assertEquals(kind != AttachmentKind.LINK, client.supports(kind), kind.name());
            }
        }

        @Test
        void postsTheAttachmentPayloadWithTheUrlOnlyAndReturnsTheMessageId() {
            server.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                    .andExpect(header("Authorization", "Bearer page-token"))
                    .andExpect(jsonPath("$.recipient.id").value("psid-1"))
                    .andExpect(jsonPath("$.message.attachment.type").value("image"))
                    .andExpect(jsonPath("$.message.attachment.payload.url").value(FILE_URL))
                    .andExpect(jsonPath("$.message.attachment.payload.is_reusable").doesNotExist())
                    .andExpect(jsonPath("$.message.text").doesNotExist())
                    .andRespond(withSuccess("{\"message_id\":\"mid.9\"}", MediaType.APPLICATION_JSON));

            assertEquals("mid.9", client.sendAttachment(thread, AttachmentKind.IMAGE, FILE_URL, STANDARD));
            server.verify();
        }

        @Test
        void mapsEachKindToTheGraphType() {
            server.expect(jsonPath("$.message.attachment.type").value("video"))
                    .andRespond(withSuccess("{\"message_id\":\"m1\"}", MediaType.APPLICATION_JSON));
            server.expect(jsonPath("$.message.attachment.type").value("audio"))
                    .andRespond(withSuccess("{\"message_id\":\"m2\"}", MediaType.APPLICATION_JSON));
            server.expect(jsonPath("$.message.attachment.type").value("file"))
                    .andRespond(withSuccess("{\"message_id\":\"m3\"}", MediaType.APPLICATION_JSON));

            client.sendAttachment(thread, AttachmentKind.VIDEO, FILE_URL, STANDARD);
            client.sendAttachment(thread, AttachmentKind.AUDIO, FILE_URL, STANDARD);
            client.sendAttachment(thread, AttachmentKind.FILE, FILE_URL, STANDARD);

            server.verify();
        }

        @Test
        void aClosedWindowAndOtherErrorsMapLikeText() {
            server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                    .body("{\"error\":{\"code\":10}}"));
            server.expect(requestTo(URL)).andRespond(withServerError());

            assertThrows(MessagingWindowClosedException.class,
                    () -> client.sendAttachment(thread, AttachmentKind.IMAGE, FILE_URL, STANDARD));
            assertThrows(ChannelSendFailedException.class,
                    () -> client.sendAttachment(thread, AttachmentKind.IMAGE, FILE_URL, STANDARD));
        }
    }

    @Nested
    class MessagingType {
        private static final String FILE_URL = "https://api.example.com/api/files/2";

        @Test
        void aStandardReplyIsAResponseWithoutATag() {
            server.expect(requestTo(URL))
                    .andExpect(jsonPath("$.messaging_type").value("RESPONSE"))
                    .andExpect(jsonPath("$.tag").doesNotExist())
                    .andRespond(withSuccess("{\"message_id\":\"m1\"}", MediaType.APPLICATION_JSON));

            client.send(thread, "hello", STANDARD);

            server.verify();
        }

        @Test
        void aHumanAgentReplyCarriesTheHumanAgentTag() {
            server.expect(requestTo(URL))
                    .andExpect(jsonPath("$.recipient.id").value("psid-1"))
                    .andExpect(jsonPath("$.message.text").value("hello"))
                    .andExpect(jsonPath("$.messaging_type").value("MESSAGE_TAG"))
                    .andExpect(jsonPath("$.tag").value("HUMAN_AGENT"))
                    .andRespond(withSuccess("{\"message_id\":\"m1\"}", MediaType.APPLICATION_JSON));

            client.send(thread, "hello", ReplyEligibility.HUMAN_AGENT);

            server.verify();
        }

        @Test
        void anAttachmentUsesTheSameMessagingType() {
            server.expect(requestTo(URL))
                    .andExpect(jsonPath("$.messaging_type").value("RESPONSE"))
                    .andExpect(jsonPath("$.tag").doesNotExist())
                    .andRespond(withSuccess("{\"message_id\":\"m1\"}", MediaType.APPLICATION_JSON));
            server.expect(requestTo(URL))
                    .andExpect(jsonPath("$.message.attachment.type").value("image"))
                    .andExpect(jsonPath("$.messaging_type").value("MESSAGE_TAG"))
                    .andExpect(jsonPath("$.tag").value("HUMAN_AGENT"))
                    .andRespond(withSuccess("{\"message_id\":\"m2\"}", MediaType.APPLICATION_JSON));

            client.sendAttachment(thread, AttachmentKind.IMAGE, FILE_URL, STANDARD);
            client.sendAttachment(thread, AttachmentKind.IMAGE, FILE_URL, ReplyEligibility.HUMAN_AGENT);

            server.verify();
        }

        @ParameterizedTest
        @EnumSource(value = ReplyEligibility.class, names = {"CLOSED", "NO_CUSTOMER_MESSAGE"})
        void aDecisionThatAllowsNoReplyIsRefusedWithoutARequest(ReplyEligibility refused) {
            assertThrows(MessagingWindowClosedException.class, () -> client.send(thread, "hello", refused));
            assertThrows(MessagingWindowClosedException.class,
                    () -> client.sendAttachment(thread, AttachmentKind.IMAGE, FILE_URL, refused));

            server.verify();
        }
    }

    @Test
    void anInvalidPageTokenMarksThePageInvalidAndAsksToReconnect() {
        server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"Session has expired\",\"code\":190,\"error_subcode\":463}}"));

        assertThrows(ChannelTokenExpiredException.class, () -> client.send(thread, "hello", STANDARD));

        verify(tokens).markTokenInvalid(Channel.MESSENGER, page.getId(), page.getPageAccessTokenEncrypted());
    }

    private double sends(String outcome) {
        return MeterCounts.of(meters, "messaging.send", "channel", "messenger", "outcome", outcome);
    }

    @Test
    void everySendOutcomeIsCountedByChannelAndOutcome() {
        server.expect(requestTo(URL)).andRespond(withSuccess("{\"message_id\":\"mid.1\"}", MediaType.APPLICATION_JSON));
        client.send(thread, "hello", STANDARD);
        server.reset();
        server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"x\",\"code\":10}}"));
        assertThrows(MessagingWindowClosedException.class, () -> client.send(thread, "hello", STANDARD));
        server.reset();
        server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"x\",\"code\":4}}"));
        assertThrows(ChannelThrottledException.class, () -> client.send(thread, "hello", STANDARD));
        server.reset();
        server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"x\",\"code\":190}}"));
        assertThrows(ChannelTokenExpiredException.class, () -> client.send(thread, "hello", STANDARD));
        server.reset();
        server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"x\",\"code\":100}}"));
        assertThrows(ChannelSendFailedException.class, () -> client.send(thread, "hello", STANDARD));

        assertEquals(1, sends("sent"));
        assertEquals(1, sends("window_closed"));
        assertEquals(1, sends("throttled"));
        assertEquals(1, sends("token_rejected"));
        assertEquals(1, sends("failed"));
    }

    @Test
    void aRefusalBeforeAnyRequestIsNotCountedAsASend() {
        assertThrows(MessagingWindowClosedException.class,
                () -> client.send(thread, "hello", ReplyEligibility.CLOSED));

        assertEquals(0, meters.getMeters().size());
    }
}
