package com.connecta.backend.mail.service;

/** Sends a password reset email. One implementation sends over SMTP, another sends nothing. */
public interface PasswordResetMailer {

    /** Throws a RuntimeException when the message cannot be sent; callers decide what to do about it. */
    void send(PasswordResetMail mail);
}
