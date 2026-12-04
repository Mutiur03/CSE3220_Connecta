package com.connecta.backend.inbox.controller;

import com.connecta.backend.support.SharedPostgres;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.connecta.backend.config.JwtProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ConversationParticipant;
import com.connecta.backend.inbox.domain.ConversationStatus;
import com.connecta.backend.inbox.domain.Message;
import com.connecta.backend.inbox.domain.Participant;
import com.connecta.backend.inbox.repository.ConversationParticipantRepository;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import com.connecta.backend.inbox.repository.ParticipantRepository;
import com.connecta.backend.org.domain.Membership;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.repository.MembershipRepository;
import com.connecta.backend.org.repository.OrganizationRepository;
import com.connecta.backend.org.service.PresenceService;
import com.connecta.backend.inbox.domain.AssignmentSource;
import com.connecta.backend.support.RandomJwtSecret;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestTokens;
import com.connecta.backend.user.domain.Role;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.repository.RoleRepository;
import com.connecta.backend.user.repository.UserRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

/**
 * GET /api/organizations/{id}/conversations against real PostgreSQL (Flyway runs the migrations): body shape,
 * both channels in one list, filters, paging validation, allowed roles (ADMIN, AGENT), 401, and the 404 for a
 * non-member and for another tenant's conversations. Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.open-in-view=false"})
@AutoConfigureMockMvc
@Import(TestClock.class)
@ContextConfiguration(initializers = RandomJwtSecret.class)
class ConversationListControllerIntegrationTests extends SharedPostgres {

    private static final String AUTH = "Authorization";

    @Autowired
    MockMvc mvc;

    @Autowired
    JwtProperties jwtProperties;

    @Autowired
    UserRepository users;

    @Autowired
    RoleRepository roles;

    @Autowired
    OrganizationRepository organizations;

    @Autowired
    MembershipRepository memberships;

    @Autowired
    ParticipantRepository participants;

    @Autowired
    ConversationRepository conversations;

    @Autowired
    ConversationParticipantRepository links;

    @Autowired
    MessageRepository messages;

    @Autowired
    PresenceService presence;

    private static String path(Organization organization) {
        return "/api/organizations/" + organization.getId() + "/conversations";
    }

    private User newUser() {
        User user = new User("u" + UUID.randomUUID() + "@example.com", "hash", "Test User");
        user.addRole(role(Roles.AGENT));
        return users.saveAndFlush(user);
    }

    private Role role(String name) {
        return roles.findByName(name).orElseThrow();
    }

    private Organization organization(String name) {
        return organizations.saveAndFlush(new Organization(name, "org-" + UUID.randomUUID()));
    }

    private Membership join(Organization organization, User user, String roleName) {
        return memberships.saveAndFlush(new Membership(organization, user, role(roleName)));
    }

    /** A conversation with one customer and one inbound message, last active at the given time. */
    private Conversation conversation(Organization organization, Channel channel, String customer, String text,
            Instant at) {
        Participant participant = participants.saveAndFlush(
                new Participant(organization, channel, "ext-" + UUID.randomUUID(), customer));
        Conversation conversation = new Conversation(organization, channel, "thread-" + UUID.randomUUID());
        conversation.recordMessageAt(at);
        conversation = conversations.saveAndFlush(conversation);
        links.saveAndFlush(new ConversationParticipant(conversation, participant));
        messages.saveAndFlush(Message.inbound(conversation, participant, "m-" + UUID.randomUUID(), text, at));
        return conversation;
    }

    @Nested
    class Listing {

        @Test
        void theSummaryCarriesTheStoredPictureAndNullWhenThereIsNone() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            join(acme, agent, Roles.AGENT);
            Conversation withPicture = conversation(acme, Channel.MESSENGER, "Bob", "Hi", TestClock.NOW);
            conversation(acme, Channel.INSTAGRAM, "Ann", "Yo", TestClock.NOW.minusSeconds(60));
            Participant bob = participants.findAll().stream().filter(p -> "Bob".equals(p.getDisplayName())
                    && p.getOrganization().getId().equals(acme.getId())).findFirst().orElseThrow();
            bob.applyProfile(null, "https://cdn.example/bob.jpg", TestClock.NOW);
            participants.saveAndFlush(bob);

            mvc.perform(get(path(acme)).header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].id").value(withPicture.getId().toString()))
                    .andExpect(jsonPath("$.content[0].avatarUrl").value("https://cdn.example/bob.jpg"))
                    .andExpect(jsonPath("$.content[1].avatarUrl").doesNotExist());
        }

        @Test
        void aMemberSeesBothChannelsNewestFirstWithTheSummaryFields() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            join(acme, agent, Roles.AGENT);
            Conversation older = conversation(acme, Channel.INSTAGRAM, "Ann", "Hi", TestClock.NOW.minusSeconds(60));
            Conversation newer = conversation(acme, Channel.MESSENGER, "Bob", "Price?", TestClock.NOW);

            mvc.perform(get(path(acme)).header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(2))
                    .andExpect(jsonPath("$.page").value(0))
                    .andExpect(jsonPath("$.size").value(20))
                    .andExpect(jsonPath("$.content[0].id").value(newer.getId().toString()))
                    .andExpect(jsonPath("$.content[0].channel").value("MESSENGER"))
                    .andExpect(jsonPath("$.content[0].status").value("OPEN"))
                    .andExpect(jsonPath("$.content[0].unread").value(false))
                    .andExpect(jsonPath("$.content[0].participantName").value("Bob"))
                    .andExpect(jsonPath("$.content[0].lastMessagePreview").value("Price?"))
                    .andExpect(jsonPath("$.content[0].lastMessageAt").exists())
                    .andExpect(jsonPath("$.content[1].id").value(older.getId().toString()));
        }

        @Test
        void anAdminMayList() throws Exception {
            User admin = newUser();
            Organization acme = organization("Acme");
            join(acme, admin, Roles.ADMIN);

            mvc.perform(get(path(acme)).header(AUTH, TestTokens.bearer(jwtProperties, admin)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(0));
        }

        @Test
        void theChannelFilterKeepsOnlyThatChannel() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            join(acme, agent, Roles.AGENT);
            conversation(acme, Channel.INSTAGRAM, "Ann", "Hi", TestClock.NOW);
            conversation(acme, Channel.MESSENGER, "Bob", "Hello", TestClock.NOW);

            mvc.perform(get(path(acme)).param("channel", "INSTAGRAM")
                            .header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].participantName").value("Ann"));
        }

        @Test
        void theStatusFilterKeepsOnlyThatStatus() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            join(acme, agent, Roles.AGENT);
            conversation(acme, Channel.INSTAGRAM, "Ann", "Hi", TestClock.NOW);
            Conversation done = conversation(acme, Channel.MESSENGER, "Bob", "Thanks", TestClock.NOW);
            done.changeStatus(ConversationStatus.CLOSED, null, TestClock.NOW);
            conversations.saveAndFlush(done);

            mvc.perform(get(path(acme)).param("status", "CLOSED")
                            .header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].participantName").value("Bob"))
                    .andExpect(jsonPath("$.content[0].status").value("CLOSED"));
        }

        @Test
        void anUnreadConversationSaysSo() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            join(acme, agent, Roles.AGENT);
            Conversation waiting = conversation(acme, Channel.INSTAGRAM, "Ann", "Hello?", TestClock.NOW);
            waiting.markUnread();
            conversations.saveAndFlush(waiting);

            mvc.perform(get(path(acme)).header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].unread").value(true));
        }

        @Test
        void theNameFilterMatchesPartOfTheCustomerNameIgnoringCase() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            join(acme, agent, Roles.AGENT);
            conversation(acme, Channel.INSTAGRAM, "Annabel", "Hi", TestClock.NOW);
            conversation(acme, Channel.MESSENGER, "Bob", "Hello", TestClock.NOW);

            mvc.perform(get(path(acme)).param("q", "NAB")
                            .header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].participantName").value("Annabel"));
        }

        @Test
        void sizeLimitsThePageButNotTheTotal() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            join(acme, agent, Roles.AGENT);
            conversation(acme, Channel.INSTAGRAM, "Ann", "Hi", TestClock.NOW);
            conversation(acme, Channel.MESSENGER, "Bob", "Hello", TestClock.NOW);

            mvc.perform(get(path(acme)).param("size", "1")
                            .header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content.length()").value(1))
                    .andExpect(jsonPath("$.size").value(1))
                    .andExpect(jsonPath("$.totalElements").value(2));
        }
    }

    @Nested
    class Assignees {

        private Conversation assign(Conversation conversation, Membership member) {
            conversation.assignTo(member, null, AssignmentSource.MANUAL);
            return conversations.saveAndFlush(conversation);
        }

        @Test
        void eachRowCarriesItsAssigneeWithPresenceAndNullWhenUnassigned() throws Exception {
            User agent = newUser();
            User holder = newUser();
            Organization acme = organization("Acme");
            join(acme, agent, Roles.AGENT);
            Membership holderMembership = join(acme, holder, Roles.AGENT);
            Conversation held = conversation(acme, Channel.MESSENGER, "Bob", "Hi", TestClock.NOW);
            assign(held, holderMembership);
            conversation(acme, Channel.INSTAGRAM, "Ann", "Yo", TestClock.NOW.minusSeconds(60));

            mvc.perform(get(path(acme)).header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].assignee.membershipId").value(holderMembership.getId().toString()))
                    .andExpect(jsonPath("$.content[0].assignee.userId").value(holder.getId().toString()))
                    .andExpect(jsonPath("$.content[0].assignee.name").value("Test User"))
                    .andExpect(jsonPath("$.content[0].assignee.online").value(false))
                    .andExpect(jsonPath("$.content[1].assignee").doesNotExist());

            presence.connected(acme.getId(), holder.getId());
            try {
                mvc.perform(get(path(acme)).header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                        .andExpect(jsonPath("$.content[0].assignee.online").value(true));
            } finally {
                presence.disconnected(acme.getId(), holder.getId());
            }
        }

        @Test
        void noneKeepsOnlyUnassignedAndCountsThemInTotalElements() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            Membership me = join(acme, agent, Roles.AGENT);
            assign(conversation(acme, Channel.MESSENGER, "Bob", "Hi", TestClock.NOW), me);
            conversation(acme, Channel.INSTAGRAM, "Ann", "Yo", TestClock.NOW.minusSeconds(60));
            conversation(acme, Channel.INSTAGRAM, "Cy", "Yo", TestClock.NOW.minusSeconds(90));

            mvc.perform(get(path(acme)).param("assignee", "none").param("size", "1")
                            .header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(2))
                    .andExpect(jsonPath("$.content.length()").value(1))
                    .andExpect(jsonPath("$.content[0].participantName").value("Ann"));
        }

        @Test
        void meKeepsOnlyTheCallersConversationsAndCombinesWithOtherFilters() throws Exception {
            User agent = newUser();
            User other = newUser();
            Organization acme = organization("Acme");
            Membership me = join(acme, agent, Roles.AGENT);
            Membership them = join(acme, other, Roles.AGENT);
            assign(conversation(acme, Channel.MESSENGER, "Bob", "Hi", TestClock.NOW), me);
            assign(conversation(acme, Channel.INSTAGRAM, "Ann", "Yo", TestClock.NOW.minusSeconds(60)), me);
            assign(conversation(acme, Channel.MESSENGER, "Cy", "Yo", TestClock.NOW.minusSeconds(90)), them);
            conversation(acme, Channel.MESSENGER, "Di", "Yo", TestClock.NOW.minusSeconds(120));

            mvc.perform(get(path(acme)).param("assignee", "me")
                            .header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(jsonPath("$.totalElements").value(2));
            mvc.perform(get(path(acme)).param("assignee", "me").param("channel", "INSTAGRAM")
                            .header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].participantName").value("Ann"));
        }

        @Test
        void anotherTenantsConversationsNeverAppearUnderAnyAssigneeFilter() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            Organization rival = organization("Rival");
            join(acme, agent, Roles.AGENT);
            conversation(rival, Channel.MESSENGER, "Eve", "Hi", TestClock.NOW);

            mvc.perform(get(path(acme)).param("assignee", "none")
                            .header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(jsonPath("$.totalElements").value(0));
        }

        @Test
        void anUnknownAssigneeValueIsABadRequest() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            join(acme, agent, Roles.AGENT);

            mvc.perform(get(path(acme)).param("assignee", "everyone")
                            .header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void withoutATokenTheAssigneeFilterIsUnauthorized() throws Exception {
            mvc.perform(get(path(organization("Acme"))).param("assignee", "me"))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Nested
    class Rejections {

        @Test
        void anUnknownChannelIsBadRequest() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            join(acme, agent, Roles.AGENT);

            mvc.perform(get(path(acme)).param("channel", "FAX")
                            .header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void anUnknownStatusIsBadRequest() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            join(acme, agent, Roles.AGENT);

            mvc.perform(get(path(acme)).param("status", "SNOOZED")
                            .header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void aSizeAboveTheMaximumIsBadRequest() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            join(acme, agent, Roles.AGENT);

            mvc.perform(get(path(acme)).param("size", "101")
                            .header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void aSizeOfZeroIsBadRequest() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            join(acme, agent, Roles.AGENT);

            mvc.perform(get(path(acme)).param("size", "0")
                            .header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void anAnonymousCallerIsUnauthorized() throws Exception {
            Organization acme = organization("Acme");

            mvc.perform(get(path(acme))).andExpect(status().isUnauthorized());
        }

        @Test
        void aNonMemberGetsA404() throws Exception {
            User outsider = newUser();
            Organization acme = organization("Acme");

            mvc.perform(get(path(acme)).header(AUTH, TestTokens.bearer(jwtProperties, outsider)))
                    .andExpect(status().isNotFound());
        }

        @Test
        void anotherTenantsConversationsAreNeverListed() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            Organization globex = organization("Globex");
            join(acme, agent, Roles.AGENT);
            conversation(globex, Channel.INSTAGRAM, "Secret", "Hidden", TestClock.NOW);

            mvc.perform(get(path(acme)).header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(0));
            mvc.perform(get(path(globex)).header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    class UnreadCount {

        @Test
        void countsOnlyUnreadConversationsOfThatOrganization() throws Exception {
            User agent = newUser();
            Organization acme = organization("Acme");
            Organization globex = organization("Globex");
            join(acme, agent, Roles.AGENT);
            join(globex, agent, Roles.AGENT);
            Conversation unread = conversation(acme, Channel.MESSENGER, "Bob", "Hi", TestClock.NOW);
            unread.markUnread();
            conversations.saveAndFlush(unread);
            conversation(acme, Channel.INSTAGRAM, "Ann", "Yo", TestClock.NOW);
            Conversation other = conversation(globex, Channel.MESSENGER, "Eve", "Hey", TestClock.NOW);
            other.markUnread();
            conversations.saveAndFlush(other);

            mvc.perform(get(path(acme) + "/unread-count").header(AUTH, TestTokens.bearer(jwtProperties, agent)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.count").value(1));
        }

        @Test
        void anAdminMayCount() throws Exception {
            User admin = newUser();
            Organization acme = organization("Acme");
            join(acme, admin, Roles.ADMIN);

            mvc.perform(get(path(acme) + "/unread-count").header(AUTH, TestTokens.bearer(jwtProperties, admin)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.count").value(0));
        }

        @Test
        void anAnonymousCallerIsUnauthorizedAndANonMemberGetsA404() throws Exception {
            User outsider = newUser();
            Organization acme = organization("Acme");

            mvc.perform(get(path(acme) + "/unread-count")).andExpect(status().isUnauthorized());
            mvc.perform(get(path(acme) + "/unread-count")
                            .header(AUTH, TestTokens.bearer(jwtProperties, outsider)))
                    .andExpect(status().isNotFound());
        }
    }
}
