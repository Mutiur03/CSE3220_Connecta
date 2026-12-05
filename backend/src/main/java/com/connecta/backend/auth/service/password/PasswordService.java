package com.connecta.backend.auth.service.password;

import com.connecta.backend.auth.service.exception.AccountNotAvailableException;
import com.connecta.backend.auth.service.password.exception.PasswordUnchangedException;
import com.connecta.backend.auth.service.password.exception.WrongPasswordException;
import com.connecta.backend.auth.service.session.SessionService;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.service.UserService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PasswordService {
    private final UserService users;
    private final PasswordEncoder passwordEncoder;
    private final SessionService sessions;

    @Transactional
    public void change(UUID userId, UUID currentSessionId, String currentPassword, String newPassword) {
        User user = users.findEnabledById(userId).orElseThrow(AccountNotAvailableException::new);
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new WrongPasswordException();
        }
        if (currentPassword.equals(newPassword)) {
            throw new PasswordUnchangedException();
        }
        users.changePasswordHash(user, passwordEncoder.encode(newPassword));
        if (currentSessionId == null) {
            sessions.revokeAll(userId);
        } else {
            sessions.revokeOthers(userId, currentSessionId);
        }
    }
}
