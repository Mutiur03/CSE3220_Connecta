package com.connecta.backend.mail.service;

import com.connecta.backend.config.MailProperties;
import com.connecta.backend.org.service.invitation.InvitationCreatedEvent;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class InvitationMailListener {
    private static final Logger log = LoggerFactory.getLogger(InvitationMailListener.class);
    private static final String ACCEPT_PATH = "/invitations/accept?token=";

    private final InvitationMailer mailer;
    private final MailProperties props;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onInvitationCreated(InvitationCreatedEvent event) {
        InvitationMail mail = new InvitationMail(event.email(), event.organizationName(), event.inviterName(),
                event.role(), acceptUrl(event.token()));
        try {
            mailer.send(mail);
        } catch (RuntimeException e) {
            log.warn("Invitation {} email could not be sent: {}", event.invitationId(), e.getClass().getSimpleName());
        }
    }

    private String acceptUrl(String token) {
        String base = props.frontendUrl();
        return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + ACCEPT_PATH + token;
    }
}
