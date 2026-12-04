package com.connecta.backend.mail.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

@ExtendWith(MockitoExtension.class)
class SmtpPasswordResetMailerTests {

    @Mock
    JavaMailSender sender;

    @Test
    void sendsAPlainTextMailWithTheLinkAndItsLifetime() {
        PasswordResetMail mail = new PasswordResetMail("jane@example.com", "Jane",
                "https://app.example.com/reset-password?token=tok-123");

        new SmtpPasswordResetMailer(sender, "connecta@example.com", "60 minutes").send(mail);

        ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender).send(sent.capture());
        SimpleMailMessage message = sent.getValue();
        assertEquals("connecta@example.com", message.getFrom());
        assertArrayEquals(new String[] {"jane@example.com"}, message.getTo());
        assertEquals("Reset your Connecta password", message.getSubject());
        assertTrue(message.getText().contains("https://app.example.com/reset-password?token=tok-123"));
        assertTrue(message.getText().contains("expires in 60 minutes"));
    }
}
