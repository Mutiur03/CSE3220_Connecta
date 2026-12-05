package com.connecta.backend.meta.service.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.InstagramProperties;
import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.meta.domain.MetaAuthorization;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.repository.MetaAuthorizationRepository;
import com.connecta.backend.meta.repository.MetaConnectedAccountRepository;
import com.connecta.backend.meta.repository.MetaConnectedPageRepository;
import com.connecta.backend.meta.service.oauth.MetaUserCallbackService.DeletionReceipt;
import com.connecta.backend.meta.service.oauth.exception.DataDeletionRequestNotFoundException;
import com.connecta.backend.meta.service.oauth.exception.InvalidSignedRequestException;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class MetaUserCallbackServiceTests {
    private static final String FB = MetaSignedRequestsTests.FB_SECRET;
    private static final String IG = MetaSignedRequestsTests.IG_SECRET;

    private MetaAuthorizationRepository authorizations;
    private MetaConnectedPageRepository pages;
    private MetaConnectedAccountRepository accounts;
    private MetaSignedRequests signer;
    private MetaUserCallbackService service;
    private Organization acme;
    private MetaAuthorization grant;

    @BeforeEach
    void setUp() {
        MetaProperties meta = new MetaProperties("app", FB, null, "config", "https://api.example.com/", null);
        signer = new MetaSignedRequests(meta, new InstagramProperties("ig-app", IG), JsonMapper.builder().build());
        authorizations = mock(MetaAuthorizationRepository.class);
        pages = mock(MetaConnectedPageRepository.class);
        accounts = mock(MetaConnectedAccountRepository.class);
        service = new MetaUserCallbackService(signer, authorizations, pages, accounts, meta, TestClock.FIXED);

        acme = new Organization("Acme", "acme");
        TestUsers.set(acme, "id", UUID.randomUUID());
        grant = new MetaAuthorization(acme);
    }

    private static String signed(String secret, String userId) {
        return MetaSignedRequestsTests.signedRequest(secret, MetaSignedRequestsTests.payload(userId));
    }

    @Nested
    class Deauthorize {
        @Test
        void anInstagramUserMarksThatAccountInvalidEverywhere() {
            service.deauthorize(signed(IG, "17841"));

            verify(accounts).markInvalidEverywhere(MetaConnectedAccount.PLATFORM_INSTAGRAM, "17841", TestClock.NOW);
            verify(authorizations, never()).findAllByMetaUserId(any());
        }

        @Test
        void aFacebookUserMarksThePagesOfTheirGrantsInvalidAndDropsTheGrants() {
            when(authorizations.findAllByMetaUserId("fb-user")).thenReturn(List.of(grant));

            service.deauthorize(signed(FB, "fb-user"));

            verify(pages).markInvalidInOrganizations(List.of(acme.getId()), TestClock.NOW);
            verify(authorizations).deleteAll(List.of(grant));
        }

        @Test
        void anUnknownFacebookUserChangesNothing() {
            when(authorizations.findAllByMetaUserId("nobody")).thenReturn(List.of());

            service.deauthorize(signed(FB, "nobody"));

            verify(pages, never()).markInvalidInOrganizations(anyCollection(), any());
        }

        @Test
        void aBadSignatureChangesNothing() {
            assertThrows(InvalidSignedRequestException.class, () -> service.deauthorize(signed("wrong", "17841")));

            verify(accounts, never()).markInvalidEverywhere(any(), any(), any());
        }
    }

    @Nested
    class DeleteUserData {
        @Test
        void anInstagramUserLosesTheAccountAndGetsAStatusUrlWithTheCode() {
            DeletionReceipt receipt = service.deleteUserData(signed(IG, "17841"));

            verify(accounts).deleteEverywhere(MetaConnectedAccount.PLATFORM_INSTAGRAM, "17841");
            assertEquals("https://api.example.com" + MetaUserCallbackService.STATUS_PATH + receipt.confirmationCode(),
                    receipt.url());
            assertTrue(signer.readCode(receipt.confirmationCode()).isPresent());
        }

        @Test
        void aFacebookUserLosesThePagesAndGrantsTheyMade() {
            when(authorizations.findAllByMetaUserId("fb-user")).thenReturn(List.of(grant));

            service.deleteUserData(signed(FB, "fb-user"));

            verify(pages).deleteInOrganizations(List.of(acme.getId()));
            verify(authorizations).deleteAll(List.of(grant));
        }

        @Test
        void anUnknownUserStillGetsAConfirmation() {
            when(authorizations.findAllByMetaUserId("nobody")).thenReturn(List.of());

            DeletionReceipt receipt = service.deleteUserData(signed(FB, "nobody"));

            verify(pages, never()).deleteInOrganizations(anyCollection());
            assertTrue(service.deletionStatus(receipt.confirmationCode()).issuedAt().equals(TestClock.NOW));
        }
    }

    @Nested
    class DeletionStatus {
        @Test
        void aCodeNotIssuedHereIsNotFound() {
            assertThrows(DataDeletionRequestNotFoundException.class, () -> service.deletionStatus("forged.code"));
        }
    }
}
