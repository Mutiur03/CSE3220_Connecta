package com.connecta.backend.meta.service.channel;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import static com.connecta.backend.inbox.domain.ReplyEligibility.STANDARD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import com.connecta.backend.support.TestUsers;
import java.util.Optional;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.repository.MetaConnectedAccountRepository;
import com.connecta.backend.org.domain.Organization;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import com.connecta.backend.meta.service.history.exception.ConversationNotLinkedException;
import com.connecta.backend.meta.service.channel.exception.MessagingWindowClosedException;
import com.connecta.backend.meta.service.channel.exception.UnsupportedAttachmentException;
import com.connecta.backend.meta.service.channel.exception.ChannelNotConnectedException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.channel.exception.ChannelSendFailedException;
import com.connecta.backend.meta.service.webhook.MessagingMetrics;
import com.connecta.backend.meta.service.oauth.MetaTokenStore;
import com.connecta.backend.meta.service.oauth.TokenCipher;

class InstagramChannelClientTests {
    private static final String KEY = "dGVzdC1vbmx5LW1ldGEtdG9rZW4ta2V5LTAwMDAwMDE=";
    private static final String URL = "https://graph.instagram.com/v27.0/me/messages";

    private final UUID organizationId = UUID.randomUUID();
    private final Organization organization = new Organization("Acme", "acme");
    private Conversation thread;
    private MetaConnectedAccountRepository accounts;
    private TokenCipher cipher;
    private MockRestServiceServer server;
    private InstagramChannelClient client;
    private MetaTokenStore tokens;
    private MetaConnectedAccount account;

    @BeforeEach
    void setUp() {
        accounts = mock(MetaConnectedAccountRepository.class);
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        MetaProperties properties = new MetaProperties("app", "secret", "v27.0", "config", "https://x", KEY);
        cipher = new TokenCipher(properties);
        TestUsers.set(organization, "id", organizationId);
        account = new MetaConnectedAccount(organization, MetaConnectedAccount.PLATFORM_INSTAGRAM, "ig-1");
        account.refresh("shop", cipher.encrypt("ig-token"), null, null, Instant.EPOCH);
        TestUsers.set(account, "id", UUID.randomUUID());
        tokens = mock(MetaTokenStore.class);
        when(accounts.findByOrganizationIdAndPlatform(any(UUID.class), eq("INSTAGRAM"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(account)));
        client = new InstagramChannelClient(accounts, cipher, tokens, properties, builder, new MessagingMetrics(new SimpleMeterRegistry()));
        thread = new Conversation(organization, Channel.INSTAGRAM, "igsid-1");
    }

    @Test
    void postsTheTextWithABearerTokenAndReturnsTheMessageId() {
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer ig-token"))
                .andExpect(jsonPath("$.recipient.id").value("igsid-1"))
                .andExpect(jsonPath("$.message.text").value("hello"))
                .andRespond(withSuccess("{\"recipient_id\":\"igsid-1\",\"message_id\":\"aWdfZA\"}",
                        MediaType.APPLICATION_JSON));

        assertEquals("aWdfZA", client.send(thread, "hello", STANDARD));
        server.verify();
    }

    @Test
    void noConnectedAccountIsNotConnected() {
        when(accounts.findByOrganizationIdAndPlatform(any(UUID.class), eq("INSTAGRAM"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        assertThrows(ChannelNotConnectedException.class, () -> client.send(thread, "hello", STANDARD));
    }

    @Test
    void anOutsideTheWindowErrorIsAClosedWindow() {
        server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"x\",\"code\":10}}"));

        assertThrows(MessagingWindowClosedException.class, () -> client.send(thread, "hello", STANDARD));
    }

    @Test
    void anyOtherGraphErrorIsASendFailure() {
        server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"x\",\"code\":1}}"));

        assertThrows(ChannelSendFailedException.class, () -> client.send(thread, "hello", STANDARD));
        verify(tokens, never()).markTokenInvalid(any(), any(), any());
    }

    @Test
    void anInvalidTokenErrorMarksTheAccountInvalidAndAsksToReconnect() {
        server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"Error validating access token\",\"code\":190}}"));

        ChannelTokenExpiredException e = assertThrows(ChannelTokenExpiredException.class,
                () -> client.send(thread, "hello", STANDARD));

        verify(tokens).markTokenInvalid(Channel.INSTAGRAM, account.getId(), account.getAccessTokenEncrypted());
        assertFalse(e.getMessage().contains("ig-token"));
    }

    @Test
    void aRevokedPermissionMarksTheAccountInvalidToo() {
        server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"x\",\"code\":230}}"));

        assertThrows(ChannelTokenExpiredException.class, () -> client.send(thread, "hello", STANDARD));
        verify(tokens).markTokenInvalid(Channel.INSTAGRAM, account.getId(), account.getAccessTokenEncrypted());
    }

    @Test
    void aFailedMarkStillAsksToReconnect() {
        server.expect(requestTo(URL)).andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"x\",\"code\":190}}"));
        doThrow(new IllegalStateException("db down")).when(tokens).markTokenInvalid(any(), any(), any());

        ChannelTokenExpiredException e = assertThrows(ChannelTokenExpiredException.class,
                () -> client.send(thread, "hello", STANDARD));
        assertEquals(1, e.getSuppressed().length);
    }

    @Nested
    class ConversationAccount {
        private MetaConnectedAccount accountWithToken(String externalId, String token) {
            MetaConnectedAccount account = new MetaConnectedAccount(organization,
                    MetaConnectedAccount.PLATFORM_INSTAGRAM, externalId);
            account.refresh("shop", cipher.encrypt(token), null, null, Instant.EPOCH);
            TestUsers.set(account, "id", UUID.randomUUID());
            return account;
        }

        @Test
        void sendsWithTheTokenOfTheAccountTheConversationBelongsToEvenWhenTheOrganizationHasTwo() {
            MetaConnectedAccount second = accountWithToken("ig-2", "second-token");
            thread.linkToInstagramAccount(second);
            when(accounts.findByIdAndOrganizationId(second.getId(), organizationId))
                    .thenReturn(Optional.of(second));
            server.expect(requestTo(URL)).andExpect(header("Authorization", "Bearer second-token"))
                    .andRespond(withSuccess("{\"message_id\":\"mid.2\"}", MediaType.APPLICATION_JSON));

            assertEquals("mid.2", client.send(thread, "hello", STANDARD));
            server.verify();
        }

        @Test
        void aLinkedAccountThatIsGoneIsNotConnected() {
            MetaConnectedAccount removed = accountWithToken("ig-3", "gone-token");
            thread.linkToInstagramAccount(removed);
            when(accounts.findByIdAndOrganizationId(removed.getId(), organizationId)).thenReturn(Optional.empty());

            assertThrows(ChannelNotConnectedException.class, () -> client.send(thread, "hello", STANDARD));
        }

        @Test
        void anUnlinkedConversationFallsBackToTheOnlyAccount() {
            server.expect(requestTo(URL)).andExpect(header("Authorization", "Bearer ig-token"))
                    .andRespond(withSuccess("{\"message_id\":\"mid.2\"}", MediaType.APPLICATION_JSON));

            assertEquals("mid.2", client.send(thread, "hello", STANDARD));
        }

        @Test
        void anUnlinkedConversationOfAnOrganizationWithSeveralAccountsIsRefused() {
            when(accounts.findByOrganizationIdAndPlatform(any(UUID.class), eq("INSTAGRAM"), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(accountWithToken("a", "t1"), accountWithToken("b", "t2"))));

            assertThrows(ConversationNotLinkedException.class, () -> client.send(thread, "hello", STANDARD));
        }
    }

    @Nested
    class Attachments {
        private static final String FILE_URL = "https://api.example.com/api/files/1";

        @Test
        void supportsImageVideoAndAudioButNotAGenericFileOrALink() {
            assertTrue(client.supports(AttachmentKind.IMAGE));
            assertTrue(client.supports(AttachmentKind.VIDEO));
            assertTrue(client.supports(AttachmentKind.AUDIO));
            assertFalse(client.supports(AttachmentKind.FILE));
            assertFalse(client.supports(AttachmentKind.LINK));
        }

        @Test
        void postsTheAttachmentPayloadWithTheAccountToken() {
            server.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                    .andExpect(header("Authorization", "Bearer ig-token"))
                    .andExpect(jsonPath("$.recipient.id").value("igsid-1"))
                    .andExpect(jsonPath("$.message.attachment.type").value("audio"))
                    .andExpect(jsonPath("$.message.attachment.payload.url").value(FILE_URL))
                    .andExpect(jsonPath("$.message.attachment.payload.is_reusable").doesNotExist())
                    .andRespond(withSuccess("{\"message_id\":\"aWdfZB\"}", MediaType.APPLICATION_JSON));

            assertEquals("aWdfZB", client.sendAttachment(thread, AttachmentKind.AUDIO, FILE_URL, STANDARD));
            server.verify();
        }

        @Test
        void aGenericFileIsRefusedWithoutCallingInstagram() {
            assertThrows(UnsupportedAttachmentException.class,
                    () -> client.sendAttachment(thread, AttachmentKind.FILE, FILE_URL, STANDARD));

            server.verify();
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
                    .andExpect(jsonPath("$.recipient.id").value("igsid-1"))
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
}
