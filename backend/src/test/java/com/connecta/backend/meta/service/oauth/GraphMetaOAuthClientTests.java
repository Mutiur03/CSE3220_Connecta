package com.connecta.backend.meta.service.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.oauth.MetaOAuthClient.MetaPage;
import com.connecta.backend.meta.service.oauth.MetaOAuthClient.MetaUserToken;
import com.connecta.backend.meta.service.oauth.exception.MetaAuthorizationFailedException;
import com.connecta.backend.support.TestClock;
import java.io.IOException;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.web.client.RestClient;

class GraphMetaOAuthClientTests {
    private static final String KEY = "dGVzdC1vbmx5LW1ldGEtdG9rZW4ta2V5LTAwMDAwMDE=";
    private static final Clock CLOCK = TestClock.FIXED;
    private static final String TOKEN_URL = "https://graph.facebook.com/v27.0/oauth/access_token";

    private MockRestServiceServer graph;
    private GraphMetaOAuthClient client;

    @BeforeEach
    void setUp() {
        MetaProperties props = new MetaProperties("test-app-id", "test-app-secret", "v27.0", "test-config-id",
                "https://api.example.com", KEY);
        RestClient.Builder builder = RestClient.builder();
        graph = MockRestServiceServer.bindTo(builder).build();
        client = new GraphMetaOAuthClient(props, builder, CLOCK);
    }

    @Nested
    class AuthorizationUrl {
        @Test
        void pointsAtTheLoginDialogWithTheAppConfigAndState() {
            String url = client.authorizationUrl("signed-state", "https://api.example.com/api/meta/oauth/callback");

            assertTrue(url.startsWith("https://www.facebook.com/v27.0/dialog/oauth?"));
            assertTrue(url.contains("client_id=test-app-id"));
            assertTrue(url.contains("config_id=test-config-id"));
            assertTrue(url.contains("response_type=code"));
            assertTrue(url.contains("state=signed-state"));
        }
    }

    @Nested
    class TokenExchange {
        @Test
        void exchangeCodeReadsTheShortLivedToken() {
            graph.expect(requestTo(startsWith(TOKEN_URL)))
                    .andExpect(method(HttpMethod.GET))
                    .andExpect(queryParam("code", "the-code"))
                    .andExpect(queryParam("client_secret", "test-app-secret"))
                    .andRespond(withSuccess("{\"access_token\":\"short\",\"expires_in\":3600}",
                            MediaType.APPLICATION_JSON));

            MetaUserToken token = client.exchangeCode("the-code", "https://api.example.com/cb");

            assertEquals("short", token.accessToken());
            assertEquals(CLOCK.instant().plusSeconds(3600), token.expiresAt());
            graph.verify();
        }

        @Test
        void extendTokenAsksForALongLivedTokenThroughFbExchange() {
            graph.expect(requestTo(startsWith(TOKEN_URL)))
                    .andExpect(method(HttpMethod.GET))
                    .andExpect(queryParam("grant_type", "fb_exchange_token"))
                    .andExpect(queryParam("fb_exchange_token", "short"))
                    .andExpect(queryParam("client_secret", "test-app-secret"))
                    .andRespond(withSuccess("{\"access_token\":\"long\",\"expires_in\":5184000}",
                            MediaType.APPLICATION_JSON));

            MetaUserToken token = client.extendToken("short");

            assertEquals("long", token.accessToken());
            assertEquals(CLOCK.instant().plusSeconds(5_184_000), token.expiresAt());
            graph.verify();
        }

        @Test
        void aGraphErrorBecomesAGenericFailureWithoutMetasText() {
            graph.expect(requestTo(startsWith(TOKEN_URL)))
                    .andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                            .body("{\"error\":{\"message\":\"Invalid verification code\",\"code\":100}}"));

            MetaAuthorizationFailedException e = assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.exchangeCode("bad", "https://api.example.com/cb"));

            assertFalse(e.getMessage().contains("Invalid verification code"));
        }
    }

    @Nested
    class PagesAndSubscriptions {
        private static final String PAGES_URL = "https://graph.facebook.com/v27.0/me/accounts";

        @Test
        void listPagesReadsEachPageWithItsToken() {
            graph.expect(requestTo(PAGES_URL + "?fields=id,name,access_token"))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer user-token"))
                    .andRespond(withSuccess("{\"data\":[{\"id\":\"p1\",\"name\":\"Page One\",\"access_token\":\"t1\"},"
                            + "{\"id\":\"p2\",\"name\":\"Page Two\",\"access_token\":\"t2\"}]}",
                            MediaType.APPLICATION_JSON));

            List<MetaPage> pages = client.listPages("user-token");

            assertEquals(List.of(new MetaPage("p1", "Page One", "t1"), new MetaPage("p2", "Page Two", "t2")), pages);
            graph.verify();
        }

        @Test
        void subscribePageAsksForMessagesAndEchoesWithThePageToken() {
            graph.expect(requestTo(startsWith("https://graph.facebook.com/v27.0/p1/subscribed_apps")))
                    .andExpect(method(HttpMethod.POST))
                    .andExpect(queryParam("subscribed_fields",
                            "messages,message_echoes,message_reactions,message_edits,message_deliveries,message_reads"))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer t1"))
                    .andExpect(noCredentialInUri())
                    .andRespond(withSuccess("{\"success\":true}", MediaType.APPLICATION_JSON));

            client.subscribePage("p1", "t1");

            graph.verify();
        }

        @Test
        void aRefusedSubscriptionIsAGenericFailure() {
            graph.expect(requestTo(startsWith("https://graph.facebook.com/v27.0/p1/subscribed_apps")))
                    .andRespond(withSuccess("{\"success\":false}", MediaType.APPLICATION_JSON));

            assertThrows(MetaAuthorizationFailedException.class, () -> client.subscribePage("p1", "t1"));
        }

        @Test
        void aRefusedUnsubscribeIsAGenericFailure() {
            graph.expect(requestTo(startsWith("https://graph.facebook.com/v27.0/p1/subscribed_apps")))
                    .andRespond(withBadRequest());

            assertThrows(MetaAuthorizationFailedException.class, () -> client.unsubscribePage("p1", "t1"));
        }

        @Test
        void fetchUserIdReadsTheAppScopedIdFromMe() {
            graph.expect(requestTo(startsWith("https://graph.facebook.com/v27.0/me?")))
                    .andExpect(queryParam("fields", "id"))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer user-token"))
                    .andExpect(noCredentialInUri())
                    .andRespond(withSuccess("{\"id\":\"10158\"}", MediaType.APPLICATION_JSON));

            assertEquals("10158", client.fetchUserId("user-token"));
        }

        @Test
        void aMissingUserIdIsAGenericFailure() {
            graph.expect(requestTo(startsWith("https://graph.facebook.com/v27.0/me?")))
                    .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

            assertThrows(MetaAuthorizationFailedException.class, () -> client.fetchUserId("user-token"));
        }

        @Test
        void aPageListErrorIsAGenericFailure() {
            graph.expect(requestTo(startsWith(PAGES_URL))).andRespond(withBadRequest());

            assertThrows(MetaAuthorizationFailedException.class, () -> client.listPages("bad-token"));
        }

        @Test
        void listPagesFollowsPagingWithTheTokenAsBearerOnly() {
            graph.expect(requestTo(startsWith(PAGES_URL)))
                    .andRespond(withSuccess("{\"data\":[{\"id\":\"p1\",\"name\":\"Page One\",\"access_token\":\"t1\"}],"
                            + "\"paging\":{\"next\":\"" + PAGES_URL + "?after=c1&access_token=user-token\"}}",
                            MediaType.APPLICATION_JSON));
            graph.expect(requestTo(PAGES_URL + "?after=c1"))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer user-token"))
                    .andRespond(withSuccess("{\"data\":[{\"id\":\"p2\",\"name\":\"Page Two\",\"access_token\":\"t2\"}],"
                            + "\"paging\":{}}", MediaType.APPLICATION_JSON));

            List<MetaPage> pages = client.listPages("user-token");

            assertEquals(List.of(new MetaPage("p1", "Page One", "t1"), new MetaPage("p2", "Page Two", "t2")), pages);
            graph.verify();
        }

        @Test
        void aPagingLinkToAnotherHostIsRefusedWithoutFollowingIt() {
            graph.expect(requestTo(startsWith(PAGES_URL)))
                    .andRespond(withSuccess("{\"data\":[{\"id\":\"p1\",\"name\":\"Page One\",\"access_token\":\"t1\"}],"
                            + "\"paging\":{\"next\":\"https://evil.example.com/me/accounts?after=c1\"}}",
                            MediaType.APPLICATION_JSON));

            assertThrows(MetaAuthorizationFailedException.class, () -> client.listPages("user-token"));
            graph.verify();
        }

        @Test
        void listPagesStopsAfterTheMaximumNumberOfPages() {
            String page = "{\"data\":[{\"id\":\"p\",\"name\":\"P\",\"access_token\":\"t\"}],"
                    + "\"paging\":{\"next\":\"" + PAGES_URL + "?after=more\"}}";
            graph.expect(ExpectedCount.times(GraphMetaOAuthClient.MAX_PAGE_LIST_PAGES), requestTo(startsWith(PAGES_URL)))
                    .andRespond(withSuccess(page, MediaType.APPLICATION_JSON));

            assertEquals(GraphMetaOAuthClient.MAX_PAGE_LIST_PAGES, client.listPages("user-token").size());
            graph.verify();
        }

        @Test
        void unsubscribePageDeletesTheAppWithTheTokenAsBearer() {
            graph.expect(requestTo("https://graph.facebook.com/v27.0/p1/subscribed_apps"))
                    .andExpect(method(HttpMethod.DELETE))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer t1"))
                    .andRespond(withSuccess("{\"success\":true}", MediaType.APPLICATION_JSON));

            client.unsubscribePage("p1", "t1");

            graph.verify();
        }

        @Test
        void aPageIsSubscribedOnlyWhenOurAppHasEveryMessageField() {
            graph.expect(requestTo("https://graph.facebook.com/v27.0/p1/subscribed_apps"))
                    .andExpect(method(HttpMethod.GET))
                    .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer t1"))
                    .andRespond(withSuccess("{\"data\":[{\"id\":\"test-app-id\",\"subscribed_fields\":"
                            + "[\"messages\",\"message_echoes\",\"message_reactions\",\"message_edits\","
                            + "\"message_deliveries\",\"message_reads\"]}]}",
                            MediaType.APPLICATION_JSON));
            graph.expect(requestTo("https://graph.facebook.com/v27.0/p2/subscribed_apps"))
                    .andRespond(withSuccess("{\"data\":[{\"id\":\"test-app-id\",\"subscribed_fields\":[\"feed\"]},"
                            + "{\"id\":\"other-app\",\"subscribed_fields\":[\"messages\",\"message_echoes\","
                            + "\"message_reactions\",\"message_edits\",\"message_deliveries\","
                            + "\"message_reads\"]}]}", MediaType.APPLICATION_JSON));

            assertTrue(client.isPageSubscribed("p1", "t1"));
            assertFalse(client.isPageSubscribed("p2", "t2"));
        }

        @Test
        void aPageSubscribedBeforeReceiptsWereAddedCountsAsNotSubscribed() {
            graph.expect(requestTo("https://graph.facebook.com/v27.0/p1/subscribed_apps"))
                    .andRespond(withSuccess("{\"data\":[{\"id\":\"test-app-id\",\"subscribed_fields\":"
                            + "[\"messages\",\"message_echoes\",\"message_reactions\",\"message_edits\"]}]}",
                            MediaType.APPLICATION_JSON));

            assertFalse(client.isPageSubscribed("p1", "t1"));
        }

        @Test
        void aRejectedPageTokenOnTheCheckIsAnExpiredToken() {
            graph.expect(requestTo("https://graph.facebook.com/v27.0/p1/subscribed_apps"))
                    .andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                            .body("{\"error\":{\"code\":190,\"message\":\"expired\"}}"));

            assertThrows(ChannelTokenExpiredException.class, () -> client.isPageSubscribed("p1", "t1"));
        }

        @Test
        void anotherCheckFailureIsAGenericFailure() {
            graph.expect(requestTo("https://graph.facebook.com/v27.0/p1/subscribed_apps"))
                    .andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON)
                            .body("{\"error\":{\"code\":2,\"message\":\"temporary\"}}"));

            assertThrows(MetaAuthorizationFailedException.class, () -> client.isPageSubscribed("p1", "t1"));
        }
    }

    private static org.hamcrest.Matcher<String> startsWith(String prefix) {
        return org.hamcrest.Matchers.startsWith(prefix);
    }

    @Nested
    class NoCredentialInUrlsOrExceptions {
        private static final String SECRET = "test-app-secret";

        @Test
        void aTransportFailureOnTheCodeExchangeLeaksNeitherTheCodeNorTheSecret() {
            graph.expect(ExpectedCount.twice(), request -> { }).andRespond(request -> {
                throw new IOException("I/O error on GET request for \"" + request.getURI() + "\": Connection reset");
            });

            assertNoneMentions(assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.exchangeCode("the-code", "https://api.example.com/cb")), SECRET, "the-code");
            assertNoneMentions(assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.extendToken("short-token-value")), SECRET, "short-token-value");
        }

        @Test
        void aTransportFailureOnTheUserTokenCallsLeaksNoToken() {
            graph.expect(ExpectedCount.times(3), request -> { }).andRespond(request -> {
                throw new IOException("I/O error on GET request for \"" + request.getURI() + "\": timed out");
            });

            assertNoneMentions(assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.listPages("user-token-value")), "user-token-value");
            assertNoneMentions(assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.fetchUserId("user-token-value")), "user-token-value");
            assertNoneMentions(assertThrows(MetaAuthorizationFailedException.class,
                    () -> client.subscribePage("p1", "user-token-value")), "user-token-value");
        }

        private void assertNoneMentions(Throwable error, String... secrets) {
            for (Throwable t = error; t != null; t = t.getCause()) {
                for (String secret : secrets) {
                    assertFalse(String.valueOf(t.getMessage()).contains(secret), t.getMessage());
                }
            }
        }
    }

    private static RequestMatcher noCredentialInUri() {
        return request -> {
            String uri = request.getURI().toString();
            assertFalse(uri.contains("access_token") || uri.contains("client_secret"), uri);
        };
    }
}
