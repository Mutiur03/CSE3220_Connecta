package com.connecta.backend.inbox.service.conversation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.auth.service.exception.AccountNotAvailableException;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.ChannelHealth;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ConversationParticipant;
import com.connecta.backend.inbox.domain.ConversationStatus;
import com.connecta.backend.inbox.domain.Participant;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import com.connecta.backend.inbox.dto.ConversationDetailResponse;
import com.connecta.backend.inbox.repository.ConversationParticipantRepository;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.org.domain.Membership;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.repository.MembershipRepository;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.member.exception.NotAMemberException;
import com.connecta.backend.org.service.TenantAccessService;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import com.connecta.backend.user.domain.Role;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.service.UserService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.springframework.context.ApplicationEventPublisher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import com.connecta.backend.inbox.service.outbound.MessagingEligibilityService;
import com.connecta.backend.inbox.service.outbound.ReplyWindow;

@ExtendWith(MockitoExtension.class)
class ConversationDetailServiceTests {
    @Mock
    ApplicationEventPublisher events;

    @Mock
    ConversationRepository conversations;

    @Mock
    ConversationParticipantRepository participants;

    @Mock
    MembershipRepository memberships;

    @Mock
    UserService users;

    @Mock
    MessagingEligibilityService eligibility;

    ConversationDetailService service;

    private final UUID organizationId = UUID.randomUUID();
    private final Organization organization = new Organization("Acme", "acme");
    private final User caller = TestUsers.user("caller@example.com", Roles.AGENT);
    private final String subject = caller.getId().toString();
    private final Conversation thread = new Conversation(organization, Channel.MESSENGER, "thread-1");
    private final ReplyWindow window = new ReplyWindow(ReplyEligibility.STANDARD,
            Instant.parse("2026-12-01T10:00:00Z"));

    @BeforeEach
    void setUp() {
        TestUsers.set(organization, "id", organizationId);
        TestUsers.set(thread, "id", UUID.randomUUID());
        TenantAccessService tenants = new TenantAccessService(memberships, RoleHierarchyImpl.fromHierarchy(
                "ROLE_OWNER > ROLE_ADMIN\nROLE_ADMIN > ROLE_AGENT"));
        service = new ConversationDetailService(conversations, participants, tenants, new ActiveCaller(users),
                TestClock.FIXED, eligibility, events);
        lenient().when(users.findEnabledById(caller.getId())).thenReturn(Optional.of(caller));
        lenient().when(eligibility.evaluate(thread)).thenReturn(window);
    }

    private void callerHolds(String roleName) {
        Membership mine = new Membership(organization, caller, new Role(roleName));
        TestUsers.set(mine, "id", UUID.randomUUID());
        when(memberships.findByOrganizationIdAndUserId(organizationId, caller.getId())).thenReturn(Optional.of(mine));
    }

    private void threadExists() {
        when(conversations.findByIdAndOrganizationId(thread.getId(), organizationId)).thenReturn(Optional.of(thread));
    }

    @Nested
    class Health {
        private ChannelHealth health() {
            callerHolds(Roles.AGENT);
            threadExists();
            return service.get(subject, organizationId, thread.getId()).channelHealth();
        }

        @Test
        void noLinkedConnectionIsOk() {
            assertEquals(ChannelHealth.OK, health());
        }

        @Test
        void aHealthyPageIsOk() {
            thread.linkToPage(new MetaConnectedPage(organization, "p1"));

            assertEquals(ChannelHealth.OK, health());
        }

        @Test
        void aRejectedPageTokenNeedsReconnect() {
            MetaConnectedPage page = new MetaConnectedPage(organization, "p1");
            TestUsers.set(page, "tokenInvalidAt", Instant.parse("2026-12-01T10:00:00Z"));
            thread.linkToPage(page);

            assertEquals(ChannelHealth.RECONNECT_NEEDED, health());
        }

        @Test
        void aFailedPageSubscriptionIsReported() {
            MetaConnectedPage page = new MetaConnectedPage(organization, "p1");
            TestUsers.set(page, "webhookSubscriptionFailedAt", Instant.parse("2026-12-01T10:00:00Z"));
            thread.linkToPage(page);

            assertEquals(ChannelHealth.SUBSCRIPTION_FAILED, health());
        }

        @Test
        void aRejectedTokenWinsOverAFailedSubscription() {
            MetaConnectedAccount account = new MetaConnectedAccount(organization, "INSTAGRAM", "ig-1");
            TestUsers.set(account, "tokenInvalidAt", Instant.parse("2026-12-01T10:00:00Z"));
            TestUsers.set(account, "webhookSubscriptionFailedAt", Instant.parse("2026-12-01T10:00:00Z"));
            thread.linkToInstagramAccount(account);

            assertEquals(ChannelHealth.RECONNECT_NEEDED, health());
        }

        @Test
        void aHealthyInstagramAccountIsOk() {
            thread.linkToInstagramAccount(new MetaConnectedAccount(organization, "INSTAGRAM", "ig-1"));

            assertEquals(ChannelHealth.OK, health());
        }
    }

    @Nested
    class Get {
        @Test
        void anAgentGetsTheConversationWithItsCustomers() {
            callerHolds(Roles.AGENT);
            threadExists();
            Participant customer = new Participant(organization, Channel.MESSENGER, "psid-1", "Rina");
            TestUsers.set(customer, "id", UUID.randomUUID());
            when(participants.findByConversationIdAndOrganizationId(thread.getId(), organizationId))
                    .thenReturn(List.of(new ConversationParticipant(thread, customer)));

            ConversationDetailResponse detail = service.get(subject, organizationId, thread.getId());

            assertEquals(thread.getId(), detail.id());
            assertEquals(Channel.MESSENGER, detail.channel());
            assertEquals(ConversationStatus.OPEN, detail.status());
            assertEquals("Rina", detail.participants().get(0).displayName());
        }

        @Test
        void theDetailCarriesTheReplyEligibilityAndWhenItsWindowEnds() {
            callerHolds(Roles.AGENT);
            threadExists();

            ConversationDetailResponse detail = service.get(subject, organizationId, thread.getId());

            assertEquals(ReplyEligibility.STANDARD, detail.replyEligibility());
            assertEquals(window.endsAt(), detail.replyWindowEndsAt());
        }

        @Test
        void theAssigneeIsIncludedAndNullWhenUnassigned() {
            callerHolds(Roles.AGENT);
            threadExists();
            assertEquals(null, service.get(subject, organizationId, thread.getId()).assignee());

            User mira = TestUsers.user("mira@example.com", Roles.AGENT);
            Membership seat = new Membership(organization, mira, new Role(Roles.AGENT));
            TestUsers.set(seat, "id", UUID.randomUUID());
            thread.assignTo(seat, null, com.connecta.backend.inbox.domain.AssignmentSource.MANUAL);

            assertEquals(seat.getId(), service.get(subject, organizationId, thread.getId()).assignee().membershipId());
        }

        @Test
        void anAdminMayReadToo() {
            callerHolds(Roles.ADMIN);
            threadExists();

            assertEquals(thread.getId(), service.get(subject, organizationId, thread.getId()).id());
        }

        @Test
        void aNonMemberIsNotFound() {
            assertThrows(NotAMemberException.class, () -> service.get(subject, organizationId, thread.getId()));
            verify(conversations, never()).findByIdAndOrganizationId(thread.getId(), organizationId);
        }

        @Test
        void anotherTenantsConversationIsNotFound() {
            callerHolds(Roles.AGENT);

            assertThrows(ConversationNotFoundException.class,
                    () -> service.get(subject, organizationId, UUID.randomUUID()));
        }
    }

    @Nested
    class UpdateStatus {
        @Test
        void closesTheConversation() {
            callerHolds(Roles.AGENT);
            threadExists();
            when(conversations.saveAndFlush(thread)).thenReturn(thread);

            ConversationDetailResponse detail =
                    service.updateStatus(subject, organizationId, thread.getId(), ConversationStatus.CLOSED);

            assertEquals(ConversationStatus.CLOSED, detail.status());
            assertSame(ConversationStatus.CLOSED, thread.getStatus());
        }

        @Test
        void closingRecordsTheCallerAndTheTime() {
            callerHolds(Roles.AGENT);
            threadExists();
            when(conversations.saveAndFlush(thread)).thenReturn(thread);

            service.updateStatus(subject, organizationId, thread.getId(), ConversationStatus.CLOSED);

            assertSame(caller, thread.getClosedBy());
            assertEquals(TestClock.NOW, thread.getClosedAt());
            verify(events).publishEvent(new ConversationUpdatedEvent(organizationId, thread.getId()));
        }

        @Test
        void closingAgainKeepsTheFirstClose() {
            callerHolds(Roles.AGENT);
            threadExists();
            User first = TestUsers.user("first@example.com", Roles.AGENT);
            thread.changeStatus(ConversationStatus.CLOSED, first, TestClock.NOW.minusSeconds(60));
            when(conversations.saveAndFlush(thread)).thenReturn(thread);

            service.updateStatus(subject, organizationId, thread.getId(), ConversationStatus.CLOSED);

            assertSame(first, thread.getClosedBy());
            assertEquals(TestClock.NOW.minusSeconds(60), thread.getClosedAt());
        }

        @Test
        void reopensAClosedConversationAndClearsTheClose() {
            callerHolds(Roles.ADMIN);
            threadExists();
            thread.changeStatus(ConversationStatus.CLOSED, caller, TestClock.NOW);
            when(conversations.saveAndFlush(thread)).thenReturn(thread);

            assertEquals(ConversationStatus.OPEN,
                    service.updateStatus(subject, organizationId, thread.getId(), ConversationStatus.OPEN).status());
            assertNull(thread.getClosedAt());
            assertNull(thread.getClosedBy());
        }

        @Test
        void aNonMemberIsNotFoundAndNothingIsSaved() {
            assertThrows(NotAMemberException.class,
                    () -> service.updateStatus(subject, organizationId, thread.getId(), ConversationStatus.CLOSED));
            verify(conversations, never()).saveAndFlush(thread);
        }

        @Test
        void anotherTenantsConversationIsNotFound() {
            callerHolds(Roles.AGENT);

            assertThrows(ConversationNotFoundException.class, () -> service.updateStatus(subject, organizationId,
                    UUID.randomUUID(), ConversationStatus.CLOSED));
        }
    }

    @Nested
    class UpdateReadState {
        @Test
        void marksTheConversationRead() {
            callerHolds(Roles.AGENT);
            threadExists();
            thread.markUnread();

            service.updateReadState(subject, organizationId, thread.getId(), false);

            assertFalse(thread.isUnread());
            verify(conversations).saveAndFlush(thread);
            verify(events).publishEvent(new ConversationUpdatedEvent(organizationId, thread.getId()));
        }

        @Test
        void anAdminMarksItUnreadAgain() {
            callerHolds(Roles.ADMIN);
            threadExists();

            service.updateReadState(subject, organizationId, thread.getId(), true);

            assertTrue(thread.isUnread());
        }

        @Test
        void aNonMemberIsNotFoundAndNothingIsSaved() {
            assertThrows(NotAMemberException.class,
                    () -> service.updateReadState(subject, organizationId, thread.getId(), false));
            verify(conversations, never()).saveAndFlush(thread);
        }

        @Test
        void anotherTenantsConversationIsNotFound() {
            callerHolds(Roles.AGENT);

            assertThrows(ConversationNotFoundException.class,
                    () -> service.updateReadState(subject, organizationId, UUID.randomUUID(), false));
        }
    }

    @Nested
    class Find {
        @Test
        void returnsTheConversationOfAMember() {
            callerHolds(Roles.AGENT);
            threadExists();

            assertSame(thread, service.find(subject, organizationId, thread.getId()));
        }

        @Test
        void aDisabledOrUnknownAccountIsRefused() {
            when(users.findEnabledById(caller.getId())).thenReturn(Optional.empty());

            assertThrows(AccountNotAvailableException.class,
                    () -> service.find(subject, organizationId, thread.getId()));
        }
    }
}
