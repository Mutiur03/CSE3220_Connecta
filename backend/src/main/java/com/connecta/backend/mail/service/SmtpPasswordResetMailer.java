package com.connecta.backend.mail.service;

import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

/** Sends the password reset link as a plain-text email through an SMTP server. */
public class SmtpPasswordResetMailer implements PasswordResetMailer {

    private final JavaMailSender sender;
    private final String from;
    private final String validFor;

    public SmtpPasswordResetMailer(JavaMailSender sender, String from, String validFor) {
        this.sender = sender;
        this.from = from;
        this.validFor = validFor;
    }

    @Override
    public void send(PasswordResetMail mail) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(mail.to());
        message.setSubject("Reset your Connecta password");
        message.setText(body(mail));
        sender.send(message);
    }

    private String body(PasswordResetMail mail) {
        return "Hi " + mail.fullName() + ",\n\n"
                + "Someone asked to reset the password of your Connecta account. Choose a new one here:\n"
                + mail.resetUrl() + "\n\n"
                + "The link works once and expires in " + validFor + ". Using it signs you out of every device.\n"
                + "If you did not ask for this, ignore this email: your password stays the same.\n";
    }
}
