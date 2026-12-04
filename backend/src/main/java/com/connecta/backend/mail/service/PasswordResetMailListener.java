package com.connecta.backend.mail.service;

import com.connecta.backend.auth.service.PasswordResetRequestedEvent;
import com.connecta.backend.config.MailProperties;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Observer of {@link PasswordResetRequestedEvent}: emails the reset link once the token is committed. A
 * failed send is logged and swallowed on purpose: the endpoint must answer the same whether or not the
 * account exists, and the user can simply ask again. The token is never logged.
 */
@Component
@RequiredArgsConstructor
public class PasswordResetMailListener {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetMailListener.class);
    private static final String RESET_PATH = "/reset-password?token=";

    private final PasswordResetMailer mailer;
    private final MailProperties props;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPasswordResetRequested(PasswordResetRequestedEvent event) {
        PasswordResetMail mail = new PasswordResetMail(event.email(), event.fullName(), resetUrl(event.token()));
        try {
            mailer.send(mail);
        } catch (RuntimeException e) {
            log.warn("Password reset email for user {} could not be sent: {}", event.userId(),
                    e.getClass().getSimpleName());
        }
    }

    private String resetUrl(String token) {
        String base = props.frontendUrl();
        return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + RESET_PATH + token;
    }
}
