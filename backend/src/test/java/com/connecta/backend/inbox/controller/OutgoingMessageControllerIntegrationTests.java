package com.connecta.backend.inbox.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.connecta.backend.config.JwtProperties;
import com.connecta.backend.inbox.domain.MessageDirection;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.service.ConversationNotFoundException;
import com.connecta.backend.inbox.service.OutgoingMessageService;
import com.connecta.backend.meta.service.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.ChannelNotConnectedException;
import com.connecta.backend.meta.service.ConversationNotLinkedException;
import com.connecta.backend.meta.service.TokenDecryptionException;
import com.connecta.backend.meta.service.MessagingWindowClosedException;
import com.connecta.backend.org.service.NotAMemberException;
import com.connecta.backend.support.MockRepositories;
import com.connecta.backend.support.TestTokens;
import com.connecta.backend.support.TestUsers;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Sending a reply with the service mocked: 202 with the queued message, validation, 401, ADMIN and AGENT
 * allowed, a non-member and another tenant 404, and the 422 of every refusal made before the reply is queued.
 */
@SpringBootTest
@AutoConfigureMockMvc
@MockRepositories
class OutgoingMessageControllerIntegrationTests {

    private final UUID orgId = UUID.randomUUID();
    private final UUID conversationId = UUID.randomUUID();
    private final String url = "/api/organizations/" + orgId + "/conversations/" + conversationId + "/messages";
    private final User agent = TestUsers.user("agent@example.com", Roles.AGENT);
    private final User admin = TestUsers.user("admin@example.com", Roles.ADMIN);

    @Autowired
    MockMvc mvc;

    @Autowired
    JwtProperties props;

    @MockitoBean
    OutgoingMessageService outgoing;

    private MockHttpServletRequestBuilder send(User user, String json) {
        return post(url).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(props, user))
                .contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private MessageResponse sent(User by) {
        return new MessageResponse(UUID.randomUUID(), MessageDirection.OUTBOUND, MessageStatus.QUEUED, null, "hello",
                Instant.parse("2026-11-24T10:00:00Z"), by.getId(), by.getFullName(), List.of());
    }

    @Test
    void anAgentSendsAndGets202WithTheQueuedMessage() throws Exception {
        MessageResponse response = sent(agent);
        when(outgoing.send(agent.getId().toString(), orgId, conversationId, "hello", null)).thenReturn(response);

        mvc.perform(send(agent, "{\"text\":\"hello\"}"))
                .andExpect(status().isAccepted())
                .andExpect(header().doesNotExist("Location"))
                .andExpect(jsonPath("$.id").value(response.id().toString()))
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.failureReason").doesNotExist())
                .andExpect(jsonPath("$.direction").value("OUTBOUND"))
                .andExpect(jsonPath("$.text").value("hello"))
                .andExpect(jsonPath("$.senderId").value(agent.getId().toString()))
                .andExpect(jsonPath("$.sentAt").exists());
    }

    @Test
    void anAdminMaySendToo() throws Exception {
        when(outgoing.send(admin.getId().toString(), orgId, conversationId, "hello", null)).thenReturn(sent(admin));

        mvc.perform(send(admin, "{\"text\":\"hello\"}")).andExpect(status().isAccepted());
    }

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"hello\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsBlankText() throws Exception {
        mvc.perform(send(agent, "{\"text\":\"   \"}")).andExpect(status().isBadRequest());

        verify(outgoing, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void rejectsMissingText() throws Exception {
        mvc.perform(send(agent, "{}")).andExpect(status().isBadRequest());
    }

    @Test
    void rejectsTextOverTheLimit() throws Exception {
        mvc.perform(send(agent, "{\"text\":\"" + "a".repeat(1001) + "\"}")).andExpect(status().isBadRequest());

        verify(outgoing, never()).send(any(), any(), any(), any(), any());
    }

    @Test
    void aNonMemberIsNotFound() throws Exception {
        when(outgoing.send(any(), any(), any(), any(), any())).thenThrow(new NotAMemberException());

        mvc.perform(send(agent, "{\"text\":\"hello\"}")).andExpect(status().isNotFound());
    }

    @Test
    void anotherTenantsConversationIsNotFound() throws Exception {
        when(outgoing.send(any(), any(), any(), any(), any())).thenThrow(new ConversationNotFoundException());

        mvc.perform(send(agent, "{\"text\":\"hello\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Conversation not found"));
    }

    @Test
    void aChannelThatIsNotConnectedIs422() throws Exception {
        when(outgoing.send(any(), any(), any(), any(), any())).thenThrow(new ChannelNotConnectedException());

        mvc.perform(send(agent, "{\"text\":\"hello\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.status").value(422));
    }

    @Test
    void aConversationNotLinkedToAnAccountIs422() throws Exception {
        when(outgoing.send(any(), any(), any(), any(), any())).thenThrow(new ConversationNotLinkedException());

        mvc.perform(send(agent, "{\"text\":\"hello\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(new ConversationNotLinkedException().getMessage()));
    }

    @Test
    void aClosedReplyWindowIs422() throws Exception {
        when(outgoing.send(any(), any(), any(), any(), any())).thenThrow(new MessagingWindowClosedException());

        mvc.perform(send(agent, "{\"text\":\"hello\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(new MessagingWindowClosedException().getMessage()));
    }

    @Test
    void aReplyRefusedByTheEligibilityCheckIs422WithItsReason() throws Exception {
        String reason = "The customer has not written yet. Meta allows a reply only after the customer writes.";
        when(outgoing.send(any(), any(), any(), any(), any())).thenThrow(new MessagingWindowClosedException(reason));

        mvc.perform(send(agent, "{\"text\":\"hello\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.detail").value(reason));
    }

    @Test
    void anUnreadableStoredTokenIs422AskingToReconnect() throws Exception {
        when(outgoing.send(any(), any(), any(), any(), any()))
                .thenThrow(new TokenDecryptionException(new IllegalStateException("secret detail")));

        mvc.perform(send(agent, "{\"text\":\"hello\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.detail").value("The channel's stored access could not be read. Reconnect the channel."));
    }

    @Test
    void aTokenMetaRejectedIs422AskingToReconnect() throws Exception {
        when(outgoing.send(any(), any(), any(), any(), any())).thenThrow(new ChannelTokenExpiredException());

        mvc.perform(send(agent, "{\"text\":\"hello\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.detail").value(
                        "Meta no longer accepts this channel's access. Reconnect this channel."));
    }
}
