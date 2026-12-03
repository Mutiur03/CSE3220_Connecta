package com.connecta.backend.meta.controller;

import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.meta.domain.MetaAuthorization;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.meta.repository.MetaAuthorizationRepository;
import com.connecta.backend.meta.repository.MetaConnectedAccountRepository;
import com.connecta.backend.meta.repository.MetaConnectedPageRepository;
import com.connecta.backend.meta.service.TokenCipher;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.repository.OrganizationRepository;
import com.connecta.backend.support.RandomJwtSecret;
import com.connecta.backend.support.SharedPostgres;
import com.connecta.backend.support.TestClock;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Meta's deauthorize and data-deletion callbacks against real PostgreSQL. They are public: a signed_request made
 * with the test app secrets is accepted, anything else is refused before a row changes. Covers the Instagram and
 * Facebook users, an unknown user, the deletion receipt and its status URL, and that conversations survive.
 * Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false"})
@AutoConfigureMockMvc
@Import(TestClock.class)
@ContextConfiguration(initializers = RandomJwtSecret.class)
class MetaUserCallbackControllerIntegrationTests extends SharedPostgres {

    /** The test app secrets from src/test/resources/application.yml. */
    private static final String FB_SECRET = "test-app-secret";
    private static final String IG_SECRET = "test-instagram-app-secret";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    OrganizationRepository organizations;

    @Autowired
    MetaAuthorizationRepository authorizations;

    @Autowired
    MetaConnectedPageRepository pages;

    @Autowired
    MetaConnectedAccountRepository accounts;

    @Autowired
    ConversationRepository conversations;

    @Autowired
    TokenCipher cipher;

    private static String signedRequest(String secret, String userId) {
        Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
        String payload = base64.encodeToString(("{\"algorithm\":\"HMAC-SHA256\",\"issued_at\":1764600000,"
                + "\"user_id\":\"" + userId + "\"}").getBytes(StandardCharsets.UTF_8));
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return base64.encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8))) + "." + payload;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static MockHttpServletRequestBuilder callback(String path, String signedRequest) {
        return post(path).contentType(MediaType.APPLICATION_FORM_URLENCODED).param("signed_request", signedRequest);
    }

    private Organization organization() {
        return organizations.saveAndFlush(new Organization("Acme", "org-" + UUID.randomUUID()));
    }

    private MetaConnectedAccount instagramAccount(Organization organization, String externalId) {
        MetaConnectedAccount account = new MetaConnectedAccount(organization, MetaConnectedAccount.PLATFORM_INSTAGRAM,
                externalId);
        account.refresh("acme_shop", cipher.encrypt("ig-token"), null, null, TestClock.NOW);
        return accounts.saveAndFlush(account);
    }

    /** A Facebook grant by {@code metaUserId} with one connected Page. */
    private MetaConnectedPage facebookPage(Organization organization, String metaUserId) {
        MetaAuthorization grant = new MetaAuthorization(organization);
        grant.replaceToken(cipher.encrypt("user-token"), null, null, TestClock.NOW);
        grant.recordMetaUser(metaUserId);
        authorizations.saveAndFlush(grant);
        MetaConnectedPage page = new MetaConnectedPage(organization, "p-" + UUID.randomUUID());
        page.replace("Page One", cipher.encrypt("page-token"), null, TestClock.NOW);
        return pages.saveAndFlush(page);
    }

    @Nested
    class Deauthorize {

        private static final String PATH = "/api/meta/deauthorize";

        @Test
        void anInstagramUserMarksTheirAccountInvalidInEveryOrganization() throws Exception {
            String userId = "ig-" + UUID.randomUUID();
            MetaConnectedAccount first = instagramAccount(organization(), userId);
            MetaConnectedAccount second = instagramAccount(organization(), userId);

            mvc.perform(callback(PATH, signedRequest(IG_SECRET, userId))).andExpect(status().isOk());

            assertNotNull(accounts.findById(first.getId()).orElseThrow().getTokenInvalidAt());
            assertNotNull(accounts.findById(second.getId()).orElseThrow().getTokenInvalidAt());
        }

        @Test
        void aFacebookUserMarksTheirGrantsPagesInvalidAndDropsTheGrant() throws Exception {
            String userId = "fb-" + UUID.randomUUID();
            Organization acme = organization();
            MetaConnectedPage page = facebookPage(acme, userId);

            mvc.perform(callback(PATH, signedRequest(FB_SECRET, userId))).andExpect(status().isOk());

            assertNotNull(pages.findById(page.getId()).orElseThrow().getTokenInvalidAt());
            assertTrue(authorizations.findByOrganizationId(acme.getId()).isEmpty());
        }

        @Test
        void anotherUsersConnectionsAreUntouched() throws Exception {
            MetaConnectedAccount account = instagramAccount(organization(), "ig-" + UUID.randomUUID());

            mvc.perform(callback(PATH, signedRequest(IG_SECRET, "unknown-user"))).andExpect(status().isOk());

            assertNull(accounts.findById(account.getId()).orElseThrow().getTokenInvalidAt());
        }

        @Test
        void aBadSignatureIsUnauthorizedAndChangesNothing() throws Exception {
            String userId = "ig-" + UUID.randomUUID();
            MetaConnectedAccount account = instagramAccount(organization(), userId);

            mvc.perform(callback(PATH, signedRequest("not-the-secret", userId)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail").value("Invalid signed_request"));

            assertNull(accounts.findById(account.getId()).orElseThrow().getTokenInvalidAt());
        }

        @Test
        void aMissingSignedRequestIsBadRequest() throws Exception {
            mvc.perform(post(PATH).contentType(MediaType.APPLICATION_FORM_URLENCODED))
                    .andExpect(status().isBadRequest());
        }
    }

    @Nested
    class DataDeletion {

        private static final String PATH = "/api/meta/data-deletion";

        @Test
        void anInstagramUsersAccountIsDeletedConversationsStayAndTheStatusIsCompleted() throws Exception {
            String userId = "ig-" + UUID.randomUUID();
            Organization acme = organization();
            MetaConnectedAccount account = instagramAccount(acme, userId);
            Conversation conversation = new Conversation(acme, Channel.INSTAGRAM, "thread-" + UUID.randomUUID());
            conversation.linkToInstagramAccount(account);
            conversation = conversations.saveAndFlush(conversation);

            String body = mvc.perform(callback(PATH, signedRequest(IG_SECRET, userId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.url", startsWith("http://localhost:8080/api/meta/data-deletion/")))
                    .andReturn().getResponse().getContentAsString();
            JsonNode receipt = json.readTree(body);
            String code = receipt.get("confirmation_code").asString();

            assertTrue(accounts.findById(account.getId()).isEmpty());
            assertNull(conversations.findById(conversation.getId()).orElseThrow().getInstagramAccount());
            assertEquals("http://localhost:8080/api/meta/data-deletion/" + code, receipt.get("url").asString());

            mvc.perform(get(PATH + "/" + code))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.confirmationCode").value(code))
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.requestedAt").value(TestClock.NOW.toString()));
        }

        @Test
        void aFacebookUsersPagesAndGrantAreDeleted() throws Exception {
            String userId = "fb-" + UUID.randomUUID();
            Organization acme = organization();
            MetaConnectedPage page = facebookPage(acme, userId);

            mvc.perform(callback(PATH, signedRequest(FB_SECRET, userId))).andExpect(status().isOk());

            assertTrue(pages.findById(page.getId()).isEmpty());
            assertTrue(authorizations.findByOrganizationId(acme.getId()).isEmpty());
        }

        @Test
        void aBadSignatureIsUnauthorizedAndDeletesNothing() throws Exception {
            String userId = "ig-" + UUID.randomUUID();
            MetaConnectedAccount account = instagramAccount(organization(), userId);

            mvc.perform(callback(PATH, signedRequest("not-the-secret", userId))).andExpect(status().isUnauthorized());

            assertTrue(accounts.findById(account.getId()).isPresent());
        }

        @Test
        void anUnknownStatusCodeIsNotFound() throws Exception {
            mvc.perform(get(PATH + "/forged.code"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.detail").value("Data deletion request not found"));
        }
    }
}
