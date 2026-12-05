package com.connecta.backend.mail.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import com.connecta.backend.auth.service.password.PasswordResetRequestedEvent;
import com.connecta.backend.config.MailProperties;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PasswordResetMailListenerTests {
    private static final PasswordResetRequestedEvent EVENT =
            new PasswordResetRequestedEvent(UUID.randomUUID(), "jane@example.com", "Jane", "tok-123");

    @Mock
    PasswordResetMailer mailer;

    private PasswordResetMailListener listener(String frontendUrl) {
        return new PasswordResetMailListener(mailer,
                new MailProperties("localhost", 1025, "", "", false, "connecta@test.local", frontendUrl));
    }

    @Test
    void sendsALinkToTheResetPageWithoutADoubleSlash() {
        listener("https://app.example.com/").onPasswordResetRequested(EVENT);

        ArgumentCaptor<PasswordResetMail> mail = ArgumentCaptor.forClass(PasswordResetMail.class);
        verify(mailer).send(mail.capture());
        assertEquals("jane@example.com", mail.getValue().to());
        assertEquals("https://app.example.com/reset-password?token=tok-123", mail.getValue().resetUrl());
    }

    @Test
    void aMailFailureIsSwallowed() {
        doThrow(new IllegalStateException("smtp down")).when(mailer).send(any());

        assertDoesNotThrow(() -> listener("https://app.example.com").onPasswordResetRequested(EVENT));
    }
}
