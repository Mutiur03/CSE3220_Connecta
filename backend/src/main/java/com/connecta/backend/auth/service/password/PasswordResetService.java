package com.connecta.backend.auth.service.password;

import com.connecta.backend.auth.domain.PasswordResetToken;
import com.connecta.backend.auth.repository.PasswordResetTokenRepository;
import com.connecta.backend.auth.service.password.exception.InvalidPasswordResetTokenException;
import com.connecta.backend.auth.service.session.SessionService;
import com.connecta.backend.config.PasswordResetProperties;
import com.connecta.backend.org.service.invitation.InvitationTokenGenerator;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.service.UserService;
import java.time.Clock;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    @Transactional
    public void request(String email) {
        users.findByEmail(User.normalizeEmail(email)).filter(User::isEnabled).ifPresent(this::issue);
    }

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
