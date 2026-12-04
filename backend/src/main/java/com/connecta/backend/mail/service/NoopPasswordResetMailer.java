package com.connecta.backend.mail.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Used when SMTP is not configured. Logs that nothing was sent, never the address, token or link. */
public class NoopPasswordResetMailer implements PasswordResetMailer {

    private static final Logger log = LoggerFactory.getLogger(NoopPasswordResetMailer.class);

    @Override
    public void send(PasswordResetMail mail) {
        log.info("Password reset email not sent: SMTP is not configured");
    }
}
