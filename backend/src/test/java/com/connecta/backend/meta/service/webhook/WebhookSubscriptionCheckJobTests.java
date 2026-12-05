package com.connecta.backend.meta.service.webhook;

import com.connecta.backend.common.service.InMemoryLocks;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.config.WebhookSubscriptionCheckProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import com.connecta.backend.meta.service.oauth.exception.MetaAuthorizationFailedException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.oauth.InstagramOAuthClient;
import com.connecta.backend.meta.service.oauth.MetaOAuthClient;
import com.connecta.backend.meta.service.oauth.MetaTokenStore;
import com.connecta.backend.meta.service.oauth.TokenCipher;
import com.connecta.backend.meta.service.graph.MeterCounts;

class WebhookSubscriptionCheckJobTests {
    private final InMemoryLocks locks = new InMemoryLocks();

    private static final String KEY = "dGVzdC1vbmx5LW1ldGEtdG9rZW4ta2V5LTAwMDAwMDE=";
    private static final Instant NOW = TestClock.NOW;

    private final MetaOAuthClient pagesClient = mock(MetaOAuthClient.class);
    private final InstagramOAuthClient instagramClient = mock(InstagramOAuthClient.class);
    private final MetaTokenStore store = mock(MetaTokenStore.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final TokenCipher cipher = new TokenCipher(new MetaProperties("a", "s", "v27.0", "c", "https://x", KEY));
    private final WebhookSubscriptionCheckJob job = job(WebhookSubscriptionCheckProperties.defaults());

    private WebhookSubscriptionCheckJob job(WebhookSubscriptionCheckProperties properties) {
        return new WebhookSubscriptionCheckJob(pagesClient, instagramClient, store, cipher, properties,
                TestClock.FIXED, new MessagingMetrics(meters), locks);
    }

    private MetaConnectedPage page(String pageId, String token) {
        MetaConnectedPage page = new MetaConnectedPage(new Organization("Acme", "acme"), pageId);
        page.replace("Page " + pageId, cipher.encrypt(token), null, NOW);
        TestUsers.set(page, "id", UUID.randomUUID());
        return page;
    }

    private MetaConnectedAccount account(String accountId, String token) {
        MetaConnectedAccount account = new MetaConnectedAccount(new Organization("Acme", "acme"),
                MetaConnectedAccount.PLATFORM_INSTAGRAM, accountId);
        account.refresh("shop", cipher.encrypt(token), null, null, NOW);
        TestUsers.set(account, "id", UUID.randomUUID());
        return account;
    }

    private void stored(List<MetaConnectedPage> pages, List<MetaConnectedAccount> accounts) {
        when(store.validPages()).thenReturn(pages);
        when(store.validAccounts()).thenReturn(accounts);
    }

    @Nested
    class Messenger {
        @Test
        void resubscribesAPageThatLostItsSubscriptionAndSkipsAHealthyOne() {
            MetaConnectedPage healthy = page("p1", "t1");
            MetaConnectedPage missing = page("p2", "t2");
            stored(List.of(healthy, missing), List.of());
            when(pagesClient.isPageSubscribed("p1", "t1")).thenReturn(true);
            when(pagesClient.isPageSubscribed("p2", "t2")).thenReturn(false);

            job.checkAll();

            verify(pagesClient, never()).subscribePage("p1", "t1");
            verify(pagesClient).subscribePage("p2", "t2");
            verify(store, never()).recordWebhookSubscription(any(), any(), anyString(), any());
        }

        @Test
        void aFailedResubscriptionIsRecordedOnThePage() {
            MetaConnectedPage page = page("p1", "t1");
            stored(List.of(page), List.of());
            when(pagesClient.isPageSubscribed("p1", "t1")).thenReturn(false);
            doThrow(new MetaAuthorizationFailedException("Meta did not subscribe the page"))
                    .when(pagesClient).subscribePage("p1", "t1");

            job.checkAll();

            verify(store).recordWebhookSubscription(Channel.MESSENGER, page.getId(),
                    page.getPageAccessTokenEncrypted(), NOW);
        }

        @Test
        void aRecoveredPageClearsItsEarlierFailure() {
            MetaConnectedPage page = page("p1", "t1");
            TestUsers.set(page, "webhookSubscriptionFailedAt", NOW.minusSeconds(3600));
            stored(List.of(page), List.of());
            when(pagesClient.isPageSubscribed("p1", "t1")).thenReturn(true);

            job.checkAll();

            verify(store).recordWebhookSubscription(Channel.MESSENGER, page.getId(),
                    page.getPageAccessTokenEncrypted(), null);
        }

        @Test
        void aRejectedPageTokenMarksThePageInvalid() {
            MetaConnectedPage page = page("p1", "t1");
            stored(List.of(page), List.of());
            when(pagesClient.isPageSubscribed("p1", "t1")).thenThrow(new ChannelTokenExpiredException());

            job.checkAll();

            verify(store).markTokenInvalid(Channel.MESSENGER, page.getId(), page.getPageAccessTokenEncrypted());
            verify(pagesClient, never()).subscribePage(anyString(), anyString());
        }
    }

    @Nested
    class Instagram {
        @Test
        void resubscribesAnAccountThatLostItsSubscriptionAndSkipsAHealthyOne() {
            stored(List.of(), List.of(account("111", "t1"), account("222", "t2")));
            when(instagramClient.isSubscribedToWebhooks("111", "t1")).thenReturn(true);
            when(instagramClient.isSubscribedToWebhooks("222", "t2")).thenReturn(false);

            job.checkAll();

            verify(instagramClient, never()).subscribeToWebhooks("111", "t1");
            verify(instagramClient).subscribeToWebhooks("222", "t2");
        }

        @Test
        void aRejectedTokenMarksTheAccountInvalid() {
            MetaConnectedAccount account = account("111", "t1");
            stored(List.of(), List.of(account));
            when(instagramClient.isSubscribedToWebhooks("111", "t1")).thenThrow(new ChannelTokenExpiredException());

            job.checkAll();

            verify(store).markTokenInvalid(Channel.INSTAGRAM, account.getId(), account.getAccessTokenEncrypted());
        }
    }

    @Nested
    class Isolation {
        @Test
        void oneFailedConnectionDoesNotStopTheOthers() {
            MetaConnectedAccount failing = account("111", "t1");
            stored(List.of(page("p1", "pt1")), List.of(failing, account("222", "t2")));
            when(pagesClient.isPageSubscribed("p1", "pt1"))
                    .thenThrow(new MetaAuthorizationFailedException("Meta page subscription check failed"));
            when(instagramClient.isSubscribedToWebhooks("111", "t1"))
                    .thenThrow(new MetaAuthorizationFailedException("Instagram request failed"));
            doThrow(new IllegalStateException("db")).when(store).recordWebhookSubscription(Channel.INSTAGRAM,
                    failing.getId(), failing.getAccessTokenEncrypted(), NOW);
            when(instagramClient.isSubscribedToWebhooks("222", "t2")).thenReturn(false);

            job.checkAll();

            verify(instagramClient).subscribeToWebhooks("222", "t2");
        }

        @Test
        void aDatabaseFailureWhileListingNeverEscapes() {
            when(store.validPages()).thenThrow(new IllegalStateException("db"));

            assertDoesNotThrow(job::checkAll);
            verifyNoInteractions(pagesClient, instagramClient);
        }

        @Test
        void turnedOffItChecksNothing() {
            job(new WebhookSubscriptionCheckProperties(false, null)).checkAll();

            verifyNoInteractions(store, pagesClient, instagramClient);
        }
    }

    @Test
    void theStartupRunChecksEveryConnection() {
        stored(List.of(page("p1", "t1")), List.of(account("111", "t2")));
        when(pagesClient.isPageSubscribed("p1", "t1")).thenReturn(false);
        when(instagramClient.isSubscribedToWebhooks("111", "t2")).thenReturn(false);

        job.checkAtStartup();

        verify(pagesClient).subscribePage("p1", "t1");
        verify(instagramClient).subscribeToWebhooks("111", "t2");
    }

    @Test
    void everyCheckIsCountedByItsOutcome() {
        MetaConnectedPage healthy = page("p1", "t1");
        MetaConnectedPage lost = page("p2", "t2");
        MetaConnectedPage rejected = page("p3", "t3");
        MetaConnectedPage broken = page("p4", "t4");
        stored(List.of(healthy, lost, rejected, broken), List.of());
        when(pagesClient.isPageSubscribed("p1", "t1")).thenReturn(true);
        when(pagesClient.isPageSubscribed("p2", "t2")).thenReturn(false);
        when(pagesClient.isPageSubscribed("p3", "t3")).thenThrow(new ChannelTokenExpiredException());
        when(pagesClient.isPageSubscribed("p4", "t4")).thenThrow(new IllegalStateException("down"));

        job.checkAll();

        for (String result : List.of("healthy", "resubscribed", "invalid", "failed")) {
            assertEquals(1, MeterCounts.of(meters, "meta.subscription.check", "result", result), result);
        }
    }

    @Test
    void skipsTheRunWhenAnotherInstanceHoldsTheLock() {
        locks.holdElsewhere(WebhookSubscriptionCheckJob.LOCK);

        job.checkAll();

        verifyNoInteractions(pagesClient, instagramClient, store);
    }
}
