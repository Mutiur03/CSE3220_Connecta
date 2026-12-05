package com.connecta.backend.meta.service.oauth;

import com.connecta.backend.common.service.InMemoryLocks;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.InstagramTokenRefreshProperties;
import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.service.oauth.MetaOAuthClient.MetaUserToken;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.webhook.MessagingMetrics;
import com.connecta.backend.meta.service.graph.MeterCounts;

@ExtendWith(OutputCaptureExtension.class)
class InstagramTokenRefreshJobTests {
    private final InMemoryLocks locks = new InMemoryLocks();

    private static final String KEY = "dGVzdC1vbmx5LW1ldGEtdG9rZW4ta2V5LTAwMDAwMDE=";
    private static final Instant NOW = TestClock.NOW;

    private final InstagramOAuthClient client = mock(InstagramOAuthClient.class);
    private final MetaTokenStore tokens = mock(MetaTokenStore.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final TokenCipher cipher = new TokenCipher(new MetaProperties("a", "s", "v27.0", "c", "https://x", KEY));

    private InstagramTokenRefreshJob job(InstagramTokenRefreshProperties properties) {
        return new InstagramTokenRefreshJob(client, tokens, cipher, properties, TestClock.FIXED, new MessagingMetrics(meters), locks);
    }

    private MetaConnectedAccount account(String token) {
        MetaConnectedAccount account = new MetaConnectedAccount(new Organization("Acme", "acme"),
                MetaConnectedAccount.PLATFORM_INSTAGRAM, "ig-" + token);
        account.refresh("shop", cipher.encrypt(token), NOW.plus(Duration.ofDays(2)), null,
                NOW.minus(Duration.ofDays(50)));
        TestUsers.set(account, "id", UUID.randomUUID());
        return account;
    }

    @Test
    void asksForTokensExpiringWithinTheWindowAndAtLeastADayOld() {
        when(tokens.dueForRefresh(any(), any())).thenReturn(List.of());

        job(InstagramTokenRefreshProperties.defaults()).refreshDue();

        verify(tokens).dueForRefresh(NOW.plus(Duration.ofDays(10)), NOW.minus(Duration.ofHours(24)));
    }

    @Test
    void doesNothingWhenDisabled() {
        job(new InstagramTokenRefreshProperties(false, null, null)).refreshDue();

        verifyNoInteractions(tokens, client);
    }

    @Test
    void storesTheNewTokenEncryptedOnlyOverTheOneItRefreshed() {
        MetaConnectedAccount account = account("old-token");
        Instant expiry = NOW.plus(Duration.ofDays(60));
        when(tokens.dueForRefresh(any(), any())).thenReturn(List.of(account));
        when(client.refreshToken("old-token")).thenReturn(new MetaUserToken("new-token", expiry));

        job(InstagramTokenRefreshProperties.defaults()).refreshDue();

        verify(tokens).storeRefreshed(eq(account.getId()), eq(account.getAccessTokenEncrypted()),
                argThat(stored -> "new-token".equals(cipher.decrypt(stored))),
                eq(expiry));
        verify(tokens, never()).markTokenInvalid(any(), any(), any());
    }

    @Test
    void aRejectedTokenIsMarkedInvalidAndTheNextAccountIsStillRefreshed(CapturedOutput output) {
        MetaConnectedAccount rejected = account("rejected-token");
        MetaConnectedAccount broken = account("broken-token");
        MetaConnectedAccount good = account("good-token");
        when(tokens.dueForRefresh(any(), any())).thenReturn(List.of(rejected, broken, good));
        when(client.refreshToken("rejected-token")).thenThrow(new ChannelTokenExpiredException());
        when(client.refreshToken("broken-token"))
                .thenThrow(new IllegalStateException("failed for broken-token"));
        when(client.refreshToken("good-token")).thenReturn(new MetaUserToken("fresh-token", NOW));

        job(InstagramTokenRefreshProperties.defaults()).refreshDue();

        verify(tokens).markTokenInvalid(Channel.INSTAGRAM, rejected.getId(), rejected.getAccessTokenEncrypted());
        verify(tokens, never()).markTokenInvalid(any(), eq(broken.getId()), any());
        verify(tokens).storeRefreshed(eq(good.getId()), eq(good.getAccessTokenEncrypted()), any(), eq(NOW));
        assertEquals(1, MeterCounts.of(meters, "meta.token.refresh", "result", "invalid"));
        assertEquals(1, MeterCounts.of(meters, "meta.token.refresh", "result", "error"));
        assertEquals(1, MeterCounts.of(meters, "meta.token.refresh", "result", "refreshed"));
        for (String token : List.of("rejected-token", "broken-token", "good-token", "fresh-token")) {
            assertFalse(output.getAll().contains(token), "the log never carries a token");
        }
    }

    @Test
    void skipsTheRunWhenAnotherInstanceHoldsTheLock() {
        locks.holdElsewhere(InstagramTokenRefreshJob.LOCK);

        job(InstagramTokenRefreshProperties.defaults()).refreshDue();

        verifyNoInteractions(tokens, client);
    }

    @Test
    void releasesTheLockAfterARunAndAfterAFailure() {
        when(tokens.dueForRefresh(any(), any())).thenThrow(new IllegalStateException("db down"));

        job(InstagramTokenRefreshProperties.defaults()).refreshDue();

        org.junit.jupiter.api.Assertions.assertFalse(locks.isHeld(InstagramTokenRefreshJob.LOCK));
    }
}
