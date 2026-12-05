package com.connecta.backend.meta.service.channel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import org.springframework.context.ApplicationEventPublisher;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.meta.domain.MetaAuthorization;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.meta.repository.MetaAuthorizationRepository;
import com.connecta.backend.meta.repository.MetaConnectedPageRepository;
import com.connecta.backend.meta.service.oauth.MetaOAuthClient.MetaPage;
import com.connecta.backend.org.domain.Membership;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.exception.InsufficientOrganizationRoleException;
import com.connecta.backend.org.service.member.exception.NotAMemberException;
import com.connecta.backend.org.service.TenantAccessService;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import com.connecta.backend.user.domain.Role;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import com.connecta.backend.meta.service.channel.exception.ChannelConnectionNotFoundException;
import com.connecta.backend.meta.service.oauth.exception.MetaAuthorizationFailedException;
import com.connecta.backend.meta.service.oauth.exception.MetaPageNotAllowedException;
import com.connecta.backend.meta.service.graph.exception.MetaNotConfiguredException;
import com.connecta.backend.meta.service.oauth.ChannelConnectedEvent;
import com.connecta.backend.meta.service.oauth.MetaAvailablePage;
import com.connecta.backend.meta.service.oauth.MetaOAuthClient;
import com.connecta.backend.meta.service.oauth.TokenCipher;

class MetaPageServiceTests {
    private static final String KEY = "dGVzdC1vbmx5LW1ldGEtdG9rZW4ta2V5LTAwMDAwMDE=";
    private static final Clock CLOCK = TestClock.FIXED;
    private static final Instant NOW = CLOCK.instant();
    private static final String USER_TOKEN = "user-token";

    private MetaAuthorizationRepository authorizations;
    private MetaConnectedPageRepository pages;
    private MetaOAuthClient meta;
    private TokenCipher cipher;
    private TenantAccessService tenants;
    private ActiveCaller callers;
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private MetaPageService service;

    private Organization acme;
    private User admin;

    @BeforeEach
    void setUp() {
        MetaProperties properties = new MetaProperties("app-id", "app-secret", null, "config-id",
                "https://api.example.com", KEY);
        authorizations = mock(MetaAuthorizationRepository.class);
        pages = mock(MetaConnectedPageRepository.class);
        meta = mock(MetaOAuthClient.class);
        cipher = new TokenCipher(properties);
        tenants = mock(TenantAccessService.class);
        callers = mock(ActiveCaller.class);
        service = new MetaPageService(properties, authorizations, pages, meta, cipher, tenants, callers, CLOCK, publisher);

        acme = new Organization("Acme", "acme");
        TestUsers.set(acme, "id", UUID.randomUUID());
        admin = TestUsers.user("admin@example.com", Roles.ADMIN);
        when(callers.load("sub")).thenReturn(admin);
        when(tenants.requireRole(acme.getId(), admin.getId(), Roles.ADMIN))
                .thenReturn(new Membership(acme, admin, new Role(Roles.ADMIN)));
    }

    private void grantTwoPages() {
        MetaAuthorization grant = new MetaAuthorization(acme);
        grant.replaceToken(cipher.encrypt(USER_TOKEN), admin, null, NOW);
        when(authorizations.findByOrganizationId(acme.getId())).thenReturn(Optional.of(grant));
        when(meta.listPages(USER_TOKEN)).thenReturn(List.of(
                new MetaPage("p1", "Page One", "page-token-1"),
                new MetaPage("p2", "Page Two", "page-token-2")));
        when(pages.save(any(MetaConnectedPage.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Nested
    class Connect {
        @Test
        void subscribesTheChosenPageAndStoresItsTokenEncrypted() {
            grantTwoPages();
            when(pages.findByOrganizationIdAndPageId(acme.getId(), "p1")).thenReturn(Optional.empty());

            List<MetaConnectedPage> connected = service.connect("sub", acme.getId(), List.of("p1"));

            verify(meta).subscribePage("p1", "page-token-1");
            assertEquals(1, connected.size());
            MetaConnectedPage saved = connected.get(0);
            assertEquals("p1", saved.getPageId());
            assertEquals("Page One", saved.getPageName());
            assertEquals("page-token-1", cipher.decrypt(saved.getPageAccessTokenEncrypted()));
            assertFalse(saved.getPageAccessTokenEncrypted().contains("page-token-1"));
            assertEquals(admin, saved.getGrantedBy());
            verify(publisher).publishEvent(any(ChannelConnectedEvent.class));
        }

        @Test
        void reconnectingAPageReplacesItsRowAndToken() {
            grantTwoPages();
            MetaConnectedPage existing = new MetaConnectedPage(acme, "p1");
            existing.replace("Old name", cipher.encrypt("old-token"), admin, NOW.minusSeconds(60));
            when(pages.findByOrganizationIdAndPageId(acme.getId(), "p1")).thenReturn(Optional.of(existing));

            List<MetaConnectedPage> connected = service.connect("sub", acme.getId(), List.of("p1"));

            assertSame(existing, connected.get(0));
            assertEquals("page-token-1", cipher.decrypt(existing.getPageAccessTokenEncrypted()));
            assertNotEquals("Old name", existing.getPageName());
            verify(pages).save(existing);
        }

        @Test
        void aPageOutsideTheGrantIsRefusedBeforeAnySubscription() {
            grantTwoPages();

            assertThrows(MetaPageNotAllowedException.class,
                    () -> service.connect("sub", acme.getId(), List.of("p1", "not-granted")));

            verify(meta, never()).subscribePage(anyString(), anyString());
            verify(pages, never()).save(any());
        }

        @Test
        void withoutAStoredGrantNothingIsConnected() {
            when(authorizations.findByOrganizationId(acme.getId())).thenReturn(Optional.empty());

            assertThrows(MetaPageNotAllowedException.class,
                    () -> service.connect("sub", acme.getId(), List.of("p1")));
            verify(meta, never()).listPages(anyString());
        }

        @Test
        void aGraphFailureOnSubscribeSavesNothing() {
            grantTwoPages();
            doThrow(new MetaAuthorizationFailedException("subscribe failed"))
                    .when(meta).subscribePage("p1", "page-token-1");

            assertThrows(MetaAuthorizationFailedException.class,
                    () -> service.connect("sub", acme.getId(), List.of("p1")));
            verify(pages, never()).save(any());
            verify(meta, never()).unsubscribePage(anyString(), anyString());
        }

        @Test
        void aLaterPageFailingUnsubscribesTheEarlierOneSubscribedByThisCall() {
            grantTwoPages();
            MetaAuthorizationFailedException failure = new MetaAuthorizationFailedException("subscribe failed");
            doThrow(failure).when(meta).subscribePage("p2", "page-token-2");
            when(pages.findAllByPageId("p1")).thenReturn(List.of());

            MetaAuthorizationFailedException thrown = assertThrows(MetaAuthorizationFailedException.class,
                    () -> service.connect("sub", acme.getId(), List.of("p1", "p2")));

            assertSame(failure, thrown);
            verify(meta).unsubscribePage("p1", "page-token-1");
            verify(meta, never()).unsubscribePage(eq("p2"), anyString());
            verify(pages, never()).save(any());
        }

        @Test
        void aPageAnOrganizationAlreadyConnectedStaysSubscribed() {
            grantTwoPages();
            doThrow(new MetaAuthorizationFailedException("subscribe failed"))
                    .when(meta).subscribePage("p2", "page-token-2");
            when(pages.findAllByPageId("p1")).thenReturn(List.of(new MetaConnectedPage(acme, "p1")));

            assertThrows(MetaAuthorizationFailedException.class,
                    () -> service.connect("sub", acme.getId(), List.of("p1", "p2")));

            verify(meta, never()).unsubscribePage(anyString(), anyString());
        }

        @Test
        void aFailedCleanupIsAttachedToTheOriginalFailure() {
            grantTwoPages();
            MetaAuthorizationFailedException cleanup = new MetaAuthorizationFailedException("unsubscribe failed");
            doThrow(new MetaAuthorizationFailedException("subscribe failed"))
                    .when(meta).subscribePage("p2", "page-token-2");
            when(pages.findAllByPageId("p1")).thenReturn(List.of());
            doThrow(cleanup).when(meta).unsubscribePage("p1", "page-token-1");

            MetaAuthorizationFailedException thrown = assertThrows(MetaAuthorizationFailedException.class,
                    () -> service.connect("sub", acme.getId(), List.of("p1", "p2")));

            assertEquals("subscribe failed", thrown.getMessage());
            assertSame(cleanup, thrown.getSuppressed()[0]);
        }

        @Test
        void aNonMemberIsNotFoundAndMetaIsNotCalled() {
            when(tenants.requireRole(acme.getId(), admin.getId(), Roles.ADMIN)).thenThrow(new NotAMemberException());

            assertThrows(NotAMemberException.class, () -> service.connect("sub", acme.getId(), List.of("p1")));
            verify(meta, never()).listPages(anyString());
        }

        @Test
        void anAdminWhoLostTheRoleIsForbidden() {
            when(tenants.requireRole(acme.getId(), admin.getId(), Roles.ADMIN))
                    .thenThrow(new InsufficientOrganizationRoleException());

            assertThrows(InsufficientOrganizationRoleException.class,
                    () -> service.connect("sub", acme.getId(), List.of("p1")));
            verify(meta, never()).subscribePage(anyString(), anyString());
        }

        @Test
        void withoutMetaSettingsItIsNotConfigured() {
            MetaProperties unset = new MetaProperties("", "", null, "", "", KEY);
            MetaPageService unconfigured = new MetaPageService(unset, authorizations, pages, meta, cipher, tenants,
                    callers, CLOCK, publisher);

            assertThrows(MetaNotConfiguredException.class,
                    () -> unconfigured.connect("sub", acme.getId(), List.of("p1")));
        }
    }

    @Nested
    class ListPages {
        @Test
        void anAdminGetsThePagesOfTheOrganization() {
            MetaConnectedPage page = new MetaConnectedPage(acme, "p1");
            page.replace("Page One", cipher.encrypt("page-token-1"), admin, NOW);
            Page<MetaConnectedPage> found = new PageImpl<>(List.of(page));
            when(pages.findByOrganizationId(eq(acme.getId()), any(Pageable.class))).thenReturn(found);

            assertSame(found, service.connectedPages("sub", acme.getId(), 0, 20));
        }

        @Test
        void aNonMemberIsNotFound() {
            when(tenants.requireRole(acme.getId(), admin.getId(), Roles.ADMIN)).thenThrow(new NotAMemberException());

            assertThrows(NotAMemberException.class, () -> service.connectedPages("sub", acme.getId(), 0, 20));
        }
    }

    @Nested
    class AvailablePages {
        @Test
        void listsTheGrantedPagesAndMarksTheConnectedOnes() {
            grantTwoPages();
            MetaConnectedPage connected = new MetaConnectedPage(acme, "p1");
            connected.replace("Page One", cipher.encrypt("page-token-1"), admin, NOW);
            when(pages.findByOrganizationId(eq(acme.getId()), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(connected)));

            List<MetaAvailablePage> available = service.availablePages("sub", acme.getId());

            assertEquals(List.of(
                    new MetaAvailablePage("p1", "Page One", true),
                    new MetaAvailablePage("p2", "Page Two", false)), available);
        }

        @Test
        void withoutAGrantThereAreNoPagesAndMetaIsNotAsked() {
            when(authorizations.findByOrganizationId(acme.getId())).thenReturn(Optional.empty());

            assertTrue(service.availablePages("sub", acme.getId()).isEmpty());
            verify(meta, never()).listPages(anyString());
        }

        @Test
        void aNonMemberIsNotFound() {
            when(tenants.requireRole(acme.getId(), admin.getId(), Roles.ADMIN)).thenThrow(new NotAMemberException());

            assertThrows(NotAMemberException.class, () -> service.availablePages("sub", acme.getId()));
            verify(meta, never()).listPages(anyString());
        }
    }

    @Nested
    class Disconnect {
        private final UUID connectionId = UUID.randomUUID();

        private MetaConnectedPage storedPage() {
            MetaConnectedPage page = new MetaConnectedPage(acme, "p1");
            page.replace("Page One", cipher.encrypt("page-token-1"), admin, NOW);
            when(pages.findByIdAndOrganizationId(connectionId, acme.getId())).thenReturn(Optional.of(page));
            when(pages.findAllByPageId("p1")).thenReturn(List.of(page));
            return page;
        }

        @Test
        void unsubscribesAtMetaThenDeletesThePage() {
            MetaConnectedPage page = storedPage();

            service.disconnect("sub", acme.getId(), connectionId);

            verify(meta).unsubscribePage("p1", "page-token-1");
            verify(pages).delete(page);
        }

        @Test
        void aFailedUnsubscribeStillDeletesThePage() {
            MetaConnectedPage page = storedPage();
            doThrow(new MetaAuthorizationFailedException("revoked")).when(meta).unsubscribePage(anyString(), anyString());

            service.disconnect("sub", acme.getId(), connectionId);

            verify(pages).delete(page);
        }

        @Test
        void aPageAnotherOrganizationStillConnectsStaysSubscribed() {
            MetaConnectedPage page = storedPage();
            when(pages.findAllByPageId("p1")).thenReturn(List.of(page, new MetaConnectedPage(acme, "p1")));

            service.disconnect("sub", acme.getId(), connectionId);

            verify(meta, never()).unsubscribePage(anyString(), anyString());
            verify(pages).delete(page);
        }

        @Test
        void aPageOfAnotherOrganizationIsNotFound() {
            when(pages.findByIdAndOrganizationId(connectionId, acme.getId())).thenReturn(Optional.empty());

            assertThrows(ChannelConnectionNotFoundException.class,
                    () -> service.disconnect("sub", acme.getId(), connectionId));
            verify(meta, never()).unsubscribePage(anyString(), anyString());
        }

        @Test
        void anAgentIsRefusedBeforeAnyLookup() {
            when(tenants.requireRole(acme.getId(), admin.getId(), Roles.ADMIN))
                    .thenThrow(new InsufficientOrganizationRoleException());

            assertThrows(InsufficientOrganizationRoleException.class,
                    () -> service.disconnect("sub", acme.getId(), connectionId));
            verify(pages, never()).findByIdAndOrganizationId(any(), any());
        }
    }
}
