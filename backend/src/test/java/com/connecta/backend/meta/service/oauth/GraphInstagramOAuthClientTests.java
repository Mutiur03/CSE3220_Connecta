package com.connecta.backend.meta.service.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.connecta.backend.config.InstagramProperties;
import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.oauth.InstagramOAuthClient.InstagramAccount;
import com.connecta.backend.meta.service.oauth.MetaOAuthClient.MetaUserToken;
import com.connecta.backend.meta.service.oauth.exception.MetaAuthorizationFailedException;
import com.connecta.backend.support.TestClock;
import java.io.IOException;
import java.time.Clock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GraphInstagramOAuthClientTests {
    private static final String KEY = "dGVzdC1vbmx5LW1ldGEtdG9rZW4ta2V5LTAwMDAwMDE=";
    private static final Clock CLOCK = TestClock.FIXED;
    private static final String SHORT_URL = "https://api.instagram.com/oauth/access_token";
    private static final String LONG_URL = "https://graph.instagram.com/v27.0/access_token";
    private static final String ME_URL = "https://graph.instagram.com/v27.0/me";

    private MockRestServiceServer server;
    private GraphInstagramOAuthClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        MetaProperties meta = new MetaProperties("fb-app", "fb-secret", "v27.0", "config",
                "https://api.example.com", KEY);
        InstagramProperties instagram = new InstagramProperties("ig-app", "ig-secret");
        client = new GraphInstagramOAuthClient(instagram, meta, builder, CLOCK);
    }

    @Nested
    class AuthorizationUrl {
        @Test
        void pointsAtInstagramLoginWithTheInstagramAppAndBusinessScopes() {
            String url = client.authorizationUrl("signed-state", "https://api.example.com/api/meta/instagram/callback");

            assertTrue(url.startsWith("https://www.instagram.com/oauth/authorize?"));
            assertTrue(url.contains("client_id=ig-app"));
            assertTrue(url.contains("instagram_business_manage_messages"));
            assertTrue(url.contains("state=signed-state"));
        }
    }

    @Nested
    class ShortLivedToken {
        @Test
        void readsAFlatResponse() {
            server.expect(requestTo(SHORT_URL)).andExpect(method(HttpMethod.POST))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("client_secret=ig-secret")))
                    .andRespond(withSuccess("{\"access_token\":\"short\",\"user_id\":17841}", MediaType.APPLICATION_JSON));

            assertEquals("short", client.exchangeCode("code", "https://api.example.com/cb").accessToken());
        }

        @Test
        void readsTheWrappedDataResponse() {
            server.expect(requestTo(SHORT_URL)).andExpect(method(HttpMethod.POST))
                    .andRespond(withSuccess("{\"data\":[{\"access_token\":\"wrapped\",\"user_id\":17841}]}",
                            MediaType.APPLICATION_JSON));

            assertEquals("wrapped", client.exchangeCode("code", "https://api.example.com/cb").accessToken());
        }

        @Test
        void anEmptyAnswerIsAGenericFailure() {
            server.expect(requestTo(SHORT_URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

            assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.exchangeCode("code", "https://api.example.com/cb"));
        }
    }

    @Nested
    class LongLivedTokenAndAccount {
        @Test
        void extendsTheTokenThroughIgExchange() {
            server.expect(requestTo(startsWithUrl(LONG_URL)))
                    .andExpect(queryParam("grant_type", "ig_exchange_token"))
                    .andRespond(withSuccess("{\"access_token\":\"long\",\"expires_in\":5184000}",
                            MediaType.APPLICATION_JSON));

            MetaUserToken token = client.extendToken("short");

            assertEquals("long", token.accessToken());
            assertEquals(CLOCK.instant().plusSeconds(5_184_000), token.expiresAt());
        }

        @Test
        void readsTheProfessionalAccountFromMe() {
            server.expect(requestTo(ME_URL + "?fields=user_id,username"))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer long"))
                    .andRespond(withSuccess("{\"user_id\":\"17841\",\"username\":\"acme_shop\"}",
                            MediaType.APPLICATION_JSON));

            InstagramAccount account = client.fetchAccount("long");

            assertEquals("17841", account.userId());
            assertEquals("acme_shop", account.username());
        }

        @Test
        void aGraphErrorBecomesAGenericFailureWithoutTheGraphText() {
            server.expect(requestTo(startsWithUrl(ME_URL)))
                    .andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                            .body("{\"error\":{\"message\":\"Invalid OAuth access token\",\"code\":190}}"));

            MetaAuthorizationFailedException e = assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.fetchAccount("bad"));

            assertFalse(e.getMessage().contains("Invalid OAuth access token"));
            assertEquals("Instagram request failed", e.getMessage());
        }
    }

    @Nested
    class RefreshToken {
        private static final String REFRESH_URL = "https://graph.instagram.com/refresh_access_token";

        @Test
        void refreshesThroughTheUnversionedEndpointAndStoresTheNewExpiry() {
            server.expect(requestTo(startsWithUrl(REFRESH_URL))).andExpect(method(HttpMethod.GET))
                    .andExpect(queryParam("grant_type", "ig_refresh_token"))
                    .andExpect(queryParam("access_token", "long"))
                    .andRespond(withSuccess("{\"access_token\":\"renewed\",\"token_type\":\"bearer\","
                            + "\"expires_in\":5183944}", MediaType.APPLICATION_JSON));

            MetaUserToken token = client.refreshToken("long");

            server.verify();
            assertEquals("renewed", token.accessToken());
            assertEquals(CLOCK.instant().plusSeconds(5_183_944), token.expiresAt());
        }

        @Test
        void aTokenMetaRejectsIsExpiredWithoutTheTokenInTheMessage() {
            server.expect(requestTo(startsWithUrl(REFRESH_URL)))
                    .andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                            .body("{\"error\":{\"message\":\"Error validating access token\",\"code\":190}}"));

            ChannelTokenExpiredException e = assertThrows(ChannelTokenExpiredException.class,
                    () -> client.refreshToken("secret-long-token"));

            assertFalse(e.getMessage().contains("secret-long-token"));
        }

        @Test
        void anyOtherFailureIsAGenericFailure() {
            server.expect(requestTo(startsWithUrl(REFRESH_URL)))
                    .andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                            .body("{\"error\":{\"message\":\"Please retry\",\"code\":2}}"));

            assertThrows(MetaAuthorizationFailedException.class, () -> client.refreshToken("long"));
        }

        @Test
        void anAnswerWithoutATokenIsAGenericFailure() {
            server.expect(requestTo(startsWithUrl(REFRESH_URL)))
                    .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

            assertThrows(MetaAuthorizationFailedException.class, () -> client.refreshToken("long"));
        }
    }

    @Nested
    class WebhookSubscription {
        private static final String SUBSCRIBED_APPS_URL = "https://graph.instagram.com/v27.0/17841/subscribed_apps";

        @Test
        void subscribesMessagesWithTheTokenAsBearerHeaderNotInTheUrl() {
            server.expect(requestTo(SUBSCRIBED_APPS_URL + "?subscribed_fields=messages"))
                    .andExpect(method(HttpMethod.POST))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer ig-token"))
                    .andRespond(withSuccess("{\"success\":true}", MediaType.APPLICATION_JSON));

            client.subscribeToWebhooks("17841", "ig-token");

            server.verify();
        }

        @Test
        void unsubscribeDeletesTheSubscriptionWithTheTokenAsBearerHeader() {
            server.expect(requestTo(SUBSCRIBED_APPS_URL))
                    .andExpect(method(HttpMethod.DELETE))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer ig-token"))
                    .andRespond(withSuccess("{\"success\":true}", MediaType.APPLICATION_JSON));

            client.unsubscribeFromWebhooks("17841", "ig-token");

            server.verify();
        }

        @Test
        void aGraphErrorBecomesTheGenericFailure() {
            server.expect(requestTo(startsWithUrl(SUBSCRIBED_APPS_URL)))
                    .andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                            .body("{\"error\":{\"message\":\"Invalid OAuth access token\",\"code\":190}}"));

            MetaAuthorizationFailedException e = assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.subscribeToWebhooks("17841", "bad"));

            assertEquals("Instagram request failed", e.getMessage());
        }

        @Test
        void anAnswerWithoutSuccessIsAFailure() {
            server.expect(requestTo(startsWithUrl(SUBSCRIBED_APPS_URL)))
                    .andRespond(withSuccess("{\"success\":false}", MediaType.APPLICATION_JSON));

            assertThrows(MetaAuthorizationFailedException.class, () -> client.subscribeToWebhooks("17841", "t"));
        }

        @Test
        void readsAnExistingMessagesSubscription() {
            server.expect(requestTo(SUBSCRIBED_APPS_URL)).andExpect(method(HttpMethod.GET))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer ig-token"))
                    .andRespond(withSuccess("{\"data\":[{\"subscribed_fields\":[\"messages\"]}]}",
                            MediaType.APPLICATION_JSON));

            assertTrue(client.isSubscribedToWebhooks("17841", "ig-token"));
        }

        @Test
        void anEmptySubscriptionListIsNotSubscribed() {
            server.expect(requestTo(SUBSCRIBED_APPS_URL))
                    .andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));

            assertFalse(client.isSubscribedToWebhooks("17841", "ig-token"));
        }

        @Test
        void aRejectedTokenOnTheCheckIsAnExpiredToken() {
            server.expect(requestTo(SUBSCRIBED_APPS_URL))
                    .andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                            .body("{\"error\":{\"message\":\"Invalid OAuth access token\",\"code\":190}}"));

            assertThrows(ChannelTokenExpiredException.class, () -> client.isSubscribedToWebhooks("17841", "bad"));
        }

        @Test
        void anotherCheckErrorIsTheGenericFailure() {
            server.expect(requestTo(SUBSCRIBED_APPS_URL))
                    .andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                            .body("{\"error\":{\"message\":\"Temporary\",\"code\":2}}"));

            assertThrows(MetaAuthorizationFailedException.class, () -> client.isSubscribedToWebhooks("17841", "t"));
        }
    }

    @Nested
    class NoTokenInExceptions {
        @Test
        void aTransportFailureOnEveryCallLeaksNoTokenOrSecret() {
            server.expect(ExpectedCount.manyTimes(), request -> { }).andRespond(request -> {
                throw new IOException("I/O error on GET request for \"" + request.getURI() + "\": reset");
            });

            assertScrubbed(assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.extendToken("short-token-value")));
            assertScrubbed(assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.fetchAccount("long-token-value")));
            assertScrubbed(assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.subscribeToWebhooks("17841", "long-token-value")));
            assertScrubbed(assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.refreshToken("long-token-value")));
            assertScrubbed(assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.exchangeCode("auth-code-value", "https://api.example.com/cb")));
        }

        @Test
        void theBearerCallsCarryNoCredentialInTheUrl() {
            server.expect(ExpectedCount.twice(), request -> {
                String uri = request.getURI().toString();
                assertFalse(uri.contains("access_token") || uri.contains("client_secret"), uri);
            }).andRespond(withSuccess("{\"user_id\":\"1\",\"success\":true}", MediaType.APPLICATION_JSON));

            client.fetchAccount("long");
            client.subscribeToWebhooks("17841", "long");

            server.verify();
        }

        private void assertScrubbed(Throwable error) {
            for (Throwable t = error; t != null; t = t.getCause()) {
                String message = String.valueOf(t.getMessage());
                for (String secret : new String[] {"short-token-value", "long-token-value", "auth-code-value",
                        "ig-secret"}) {
                    assertFalse(message.contains(secret), message);
                }
            }
        }
    }

    private static org.hamcrest.Matcher<String> startsWithUrl(String prefix) {
        return org.hamcrest.Matchers.startsWith(prefix);
    }
}
