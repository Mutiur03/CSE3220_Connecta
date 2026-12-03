package com.connecta.backend.meta.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestUsers;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class MetaConnectionResponseTests {

    private final Organization organization = new Organization("Acme", "acme");
    private final Instant at = Instant.parse("2026-12-01T10:00:00Z");

    @Test
    void pageCarriesSyncAndHealthState() {
        MetaConnectedPage page = new MetaConnectedPage(organization, "p1");
        page.markSynced(at);
        TestUsers.set(page, "tokenInvalidAt", at);
        TestUsers.set(page, "webhookSubscriptionFailedAt", at);

        MetaPageResponse response = MetaPageResponse.from(page);

        assertEquals(at, response.lastSyncedAt());
        assertEquals(at, response.tokenInvalidAt());
        assertEquals(at, response.webhookSubscriptionFailedAt());
    }

    @Test
    void healthyPageHasNoFailureTimestamps() {
        MetaPageResponse response = MetaPageResponse.from(new MetaConnectedPage(organization, "p1"));

        assertNull(response.lastSyncedAt());
        assertNull(response.tokenInvalidAt());
    }

    @Test
    void accountCarriesExpiryAndHealthState() {
        MetaConnectedAccount account = new MetaConnectedAccount(organization, "INSTAGRAM", "ig-1");
        account.markSynced(at);
        TestUsers.set(account, "tokenExpiresAt", at.plusSeconds(60));
        TestUsers.set(account, "tokenInvalidAt", at);

        MetaConnectedAccountResponse response = MetaConnectedAccountResponse.from(account);

        assertEquals(at, response.lastSyncedAt());
        assertEquals(at.plusSeconds(60), response.tokenExpiresAt());
        assertEquals(at, response.tokenInvalidAt());
    }
}
