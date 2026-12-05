package com.connecta.backend.meta.service.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.meta.repository.MetaConnectedAccountRepository;
import com.connecta.backend.meta.repository.MetaConnectedPageRepository;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.history.HistoryAccountStore;
import com.connecta.backend.meta.service.history.PendingHistoryImport;
import com.connecta.backend.meta.service.oauth.MetaOAuthClient.MetaUserToken;
import com.connecta.backend.meta.service.oauth.exception.MetaAuthorizationFailedException;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.repository.OrganizationRepository;
import com.connecta.backend.support.RandomJwtSecret;
import com.connecta.backend.support.SharedPostgres;
import com.connecta.backend.support.TestClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false"})
@Import(TestClock.class)
@ContextConfiguration(initializers = RandomJwtSecret.class)
class MetaTokenStoreIntegrationTests extends SharedPostgres {
    private static final Instant NOW = TestClock.NOW;
    private static final Instant TWO_DAYS_AGO = NOW.minus(Duration.ofDays(2));

    @MockitoBean
    InstagramOAuthClient instagram;

    @Autowired
    MetaTokenStore tokens;

    @Autowired
    InstagramTokenRefreshJob job;

    @Autowired
    HistoryAccountStore history;

    @Autowired
    OrganizationRepository organizations;

    @Autowired
    MetaConnectedAccountRepository accounts;

    @Autowired
    MetaConnectedPageRepository pages;

    @Autowired
    TokenCipher cipher;

    private Organization organization;

    @BeforeEach
    void setUp() {
        organization = organizations.saveAndFlush(new Organization("Org " + UUID.randomUUID(),
                "org-" + UUID.randomUUID()));
    }

    private MetaConnectedAccount account(String token, Instant expiresAt, Instant storedAt) {
        MetaConnectedAccount account = new MetaConnectedAccount(organization,
                MetaConnectedAccount.PLATFORM_INSTAGRAM, "ig-" + UUID.randomUUID());
        account.refresh("shop", cipher.encrypt(token), expiresAt, null, storedAt);
        return accounts.saveAndFlush(account);
    }

    private MetaConnectedPage page(String token) {
        MetaConnectedPage page = new MetaConnectedPage(organization, "p-" + UUID.randomUUID());
        page.replace("Shop", cipher.encrypt(token), null, NOW);
        return pages.saveAndFlush(page);
    }

    private MetaConnectedAccount reload(MetaConnectedAccount account) {
        return accounts.findById(account.getId()).orElseThrow();
    }

    @Nested
    class ConditionalWrites {
        @Test
        void twoRefreshesOfTheSameTokenWriteOnlyOnce() {
            MetaConnectedAccount account = account("old", NOW.plus(Duration.ofDays(5)), TWO_DAYS_AGO);
            String old = account.getAccessTokenEncrypted();
            String first = cipher.encrypt("first");
            Instant expiry = NOW.plus(Duration.ofDays(60));

            assertTrue(tokens.storeRefreshed(account.getId(), old, first, expiry));
            assertFalse(tokens.storeRefreshed(account.getId(), old, cipher.encrypt("second"), expiry));

            MetaConnectedAccount stored = reload(account);
            assertEquals("first", cipher.decrypt(stored.getAccessTokenEncrypted()));
            assertEquals(expiry, stored.getTokenExpiresAt());
            assertEquals(NOW, stored.getUpdatedAt());
        }

        @Test
        void aRejectedTokenIsMarkedInvalid() {
            MetaConnectedAccount account = account("t", null, NOW);

            tokens.markTokenInvalid(Channel.INSTAGRAM, account.getId(), account.getAccessTokenEncrypted());

            assertEquals(NOW, reload(account).getTokenInvalidAt());
        }

        @Test
        void aReconnectClearsTheMarkAndALateRejectionOfTheOldTokenChangesNothing() {
            MetaConnectedAccount account = account("old", null, NOW);
            String oldToken = account.getAccessTokenEncrypted();
            tokens.markTokenInvalid(Channel.INSTAGRAM, account.getId(), oldToken);

            MetaConnectedAccount reconnected = reload(account);
            reconnected.refresh("shop", cipher.encrypt("new"), NOW.plus(Duration.ofDays(60)), null, NOW);
            accounts.saveAndFlush(reconnected);
            assertNull(reload(account).getTokenInvalidAt());

            tokens.markTokenInvalid(Channel.INSTAGRAM, account.getId(), oldToken);
            assertNull(reload(account).getTokenInvalidAt());
        }

        @Test
        void aPageReconnectClearsItsMark() {
            MetaConnectedPage page = page("page-token");
            tokens.markTokenInvalid(Channel.MESSENGER, page.getId(), page.getPageAccessTokenEncrypted());
            MetaConnectedPage marked = pages.findById(page.getId()).orElseThrow();
            assertNotNull(marked.getTokenInvalidAt());

            marked.replace("Shop", cipher.encrypt("new-page-token"), null, NOW);
            pages.saveAndFlush(marked);

            assertNull(pages.findById(page.getId()).orElseThrow().getTokenInvalidAt());
        }

        @Test
        void aSubscriptionOutcomeIsRecordedAndClearedOnlyForTheTokenThatWasUsed() {
            MetaConnectedPage page = page("page-token");
            String token = page.getPageAccessTokenEncrypted();

            tokens.recordWebhookSubscription(Channel.MESSENGER, page.getId(), token, NOW);
            assertEquals(NOW, pages.findById(page.getId()).orElseThrow().getWebhookSubscriptionFailedAt());

            tokens.recordWebhookSubscription(Channel.MESSENGER, page.getId(), cipher.encrypt("other"), null);
            assertEquals(NOW, pages.findById(page.getId()).orElseThrow().getWebhookSubscriptionFailedAt());

            tokens.recordWebhookSubscription(Channel.MESSENGER, page.getId(), token, null);
            assertNull(pages.findById(page.getId()).orElseThrow().getWebhookSubscriptionFailedAt());
        }

        @Test
        void anInstagramSubscriptionFailureIsRecorded() {
            MetaConnectedAccount account = account("t", null, NOW);

            tokens.recordWebhookSubscription(Channel.INSTAGRAM, account.getId(), account.getAccessTokenEncrypted(),
                    NOW);

            assertEquals(NOW, reload(account).getWebhookSubscriptionFailedAt());
        }
    }

    @Nested
    class DueForRefresh {
        private List<UUID> dueIds() {
            return tokens.dueForRefresh(NOW.plus(Duration.ofDays(10)), NOW.minus(Duration.ofHours(24))).stream()
                    .map(MetaConnectedAccount::getId).toList();
        }

        @Test
        void selectsOldTokensExpiringSoonOrWithoutAKnownExpiry() {
            MetaConnectedAccount soon = account("a", NOW.plus(Duration.ofDays(3)), TWO_DAYS_AGO);
            MetaConnectedAccount unknown = account("b", null, TWO_DAYS_AGO);
            MetaConnectedAccount later = account("c", NOW.plus(Duration.ofDays(40)), TWO_DAYS_AGO);
            MetaConnectedAccount young = account("d", NOW.plus(Duration.ofDays(3)), NOW.minus(Duration.ofHours(2)));
            MetaConnectedAccount invalid = account("e", NOW.plus(Duration.ofDays(3)), TWO_DAYS_AGO);
            tokens.markTokenInvalid(Channel.INSTAGRAM, invalid.getId(), invalid.getAccessTokenEncrypted());

            List<UUID> due = dueIds();

            assertTrue(due.contains(soon.getId()));
            assertTrue(due.contains(unknown.getId()));
            assertFalse(due.contains(later.getId()));
            assertFalse(due.contains(young.getId()));
            assertFalse(due.contains(invalid.getId()));
        }
    }

    @Nested
    class RefreshJob {
        @Test
        void refreshesEachDueTokenAndOneFailureNeverStopsTheOthers() {
            String marker = UUID.randomUUID().toString();
            MetaConnectedAccount rejected = account("rejected-" + marker, NOW.plus(Duration.ofDays(2)),
                    TWO_DAYS_AGO);
            MetaConnectedAccount broken = account("broken-" + marker, NOW.plus(Duration.ofDays(2)), TWO_DAYS_AGO);
            MetaConnectedAccount good = account("good-" + marker, NOW.plus(Duration.ofDays(2)), TWO_DAYS_AGO);
            Instant newExpiry = NOW.plus(Duration.ofDays(60));
            when(instagram.refreshToken("rejected-" + marker)).thenThrow(new ChannelTokenExpiredException());
            when(instagram.refreshToken("broken-" + marker))
                    .thenThrow(new MetaAuthorizationFailedException("Instagram request failed"));
            when(instagram.refreshToken("good-" + marker))
                    .thenReturn(new MetaUserToken("fresh-" + marker, newExpiry));

            job.refreshDue();

            MetaConnectedAccount refreshed = reload(good);
            assertEquals("fresh-" + marker, cipher.decrypt(refreshed.getAccessTokenEncrypted()));
            assertEquals(newExpiry, refreshed.getTokenExpiresAt());
            assertNull(refreshed.getTokenInvalidAt());
            assertEquals(NOW, reload(rejected).getTokenInvalidAt());
            MetaConnectedAccount untouched = reload(broken);
            assertNull(untouched.getTokenInvalidAt());
            assertEquals(broken.getAccessTokenEncrypted(), untouched.getAccessTokenEncrypted());
        }
    }

    @Nested
    class ImportAndSyncLists {
        @Test
        void invalidConnectionsAreNeitherImportedNorSynced() {
            MetaConnectedPage validPage = page("valid");
            MetaConnectedPage invalidPage = page("invalid");
            MetaConnectedAccount validAccount = account("valid", null, NOW);
            MetaConnectedAccount invalidAccount = account("invalid", null, NOW);
            tokens.markTokenInvalid(Channel.MESSENGER, invalidPage.getId(),
                    invalidPage.getPageAccessTokenEncrypted());
            tokens.markTokenInvalid(Channel.INSTAGRAM, invalidAccount.getId(),
                    invalidAccount.getAccessTokenEncrypted());

            for (List<PendingHistoryImport> listed : List.of(history.pending(), history.connected())) {
                List<UUID> ids = listed.stream().map(PendingHistoryImport::accountId).toList();
                assertTrue(ids.contains(validPage.getId()));
                assertTrue(ids.contains(validAccount.getId()));
                assertFalse(ids.contains(invalidPage.getId()));
                assertFalse(ids.contains(invalidAccount.getId()));
            }
        }
    }
}
