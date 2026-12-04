package com.connecta.backend.auth.service;

import com.connecta.backend.auth.domain.PasswordResetToken;
import com.connecta.backend.auth.repository.PasswordResetTokenRepository;
import com.connecta.backend.config.PasswordResetProperties;
import com.connecta.backend.org.service.InvitationTokenGenerator;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.service.UserService;
import java.time.Clock;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lets a user who forgot their password choose a new one through an emailed, single-use link. */
@Service
@RequiredArgsConstructor
public class PasswordResetService {

    private final UserService users;
    private final PasswordResetTokenRepository tokens;
    private final InvitationTokenGenerator tokenGenerator;
    private final PasswordResetProperties props;
    private final PasswordEncoder passwordEncoder;
    private final SessionService sessions;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    /**
     * Issues a link for an enabled account and emails it after commit. An unknown or disabled address does
     * nothing and says nothing, so the endpoint cannot be used to find out who has an account.
     */
    @Transactional
    public void request(String email) {
        users.findByEmail(User.normalizeEmail(email)).filter(User::isEnabled).ifPresent(this::issue);
    }

    /** Sets the new password, kills the link and its siblings, and signs the user out everywhere. */
    @Transactional
    public void reset(String rawToken, String newPassword) {
        PasswordResetToken token = tokens.findByTokenHash(tokenGenerator.hash(rawToken))
                .orElseThrow(InvalidPasswordResetTokenException::new);
        User user = token.getUser();
        if (token.isExpired(clock.instant()) || !user.isEnabled() || tokens.consume(token.getId()) == 0) {
            throw new InvalidPasswordResetTokenException();
        }
        users.changePasswordHash(user, passwordEncoder.encode(newPassword));
        tokens.deleteAllForUser(user.getId());
        sessions.revokeAll(user.getId());
    }

    private void issue(User user) {
        Instant now = clock.instant();
        InvitationTokenGenerator.Issued issued = tokenGenerator.issue();
        tokens.deleteAllForUser(user.getId());
        tokens.save(new PasswordResetToken(user, issued.hash(), now.plus(props.ttl()), now));
        events.publishEvent(new PasswordResetRequestedEvent(user.getId(), user.getEmail(), user.getFullName(),
                issued.raw()));
    }
}
