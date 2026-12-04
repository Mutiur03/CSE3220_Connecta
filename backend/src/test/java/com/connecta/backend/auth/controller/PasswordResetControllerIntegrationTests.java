package com.connecta.backend.auth.controller;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.connecta.backend.auth.service.InvalidPasswordResetTokenException;
import com.connecta.backend.auth.service.PasswordResetService;
import com.connecta.backend.support.MockRepositories;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Both endpoints are public: no token is sent, so a 401 here would mean the security rule is missing. */
@SpringBootTest
@AutoConfigureMockMvc
@MockRepositories
class PasswordResetControllerIntegrationTests {

    static final String REQUEST = "{\"email\":\"jane@example.com\"}";
    static final String RESET = "{\"token\":\"raw-token\",\"newPassword\":\"brand-new-password\"}";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    PasswordResetService resets;

    private static MockHttpServletRequestBuilder json(String path, String body) {
        return post(path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void requestAnswers202WithoutASignIn() throws Exception {
        mvc.perform(json("/api/auth/password-reset-requests", REQUEST)).andExpect(status().isAccepted());

        verify(resets).request("jane@example.com");
    }

    @Test
    void requestRejectsAMalformedEmail() throws Exception {
        mvc.perform(json("/api/auth/password-reset-requests", "{\"email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(resets);
    }

    @Test
    void resetAnswers204WithoutASignIn() throws Exception {
        mvc.perform(json("/api/auth/password-resets", RESET)).andExpect(status().isNoContent());

        verify(resets).reset("raw-token", "brand-new-password");
    }

    @Test
    void resetRejectsAShortPassword() throws Exception {
        mvc.perform(json("/api/auth/password-resets", "{\"token\":\"raw-token\",\"newPassword\":\"short\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(resets);
    }

    @Test
    void anInvalidOrExpiredLinkIs422WithAProblemBody() throws Exception {
        doThrow(new InvalidPasswordResetTokenException()).when(resets).reset("raw-token", "brand-new-password");

        mvc.perform(json("/api/auth/password-resets", RESET))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.detail").value("This password reset link is invalid or has expired"));
    }
}
