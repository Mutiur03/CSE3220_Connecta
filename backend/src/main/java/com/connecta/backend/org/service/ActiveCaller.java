package com.connecta.backend.org.service;

import com.connecta.backend.auth.service.exception.AccountNotAvailableException;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.service.UserService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ActiveCaller {
    private final UserService users;

    public User load(String subject) {
        return users.findEnabledById(parseUserId(subject)).orElseThrow(AccountNotAvailableException::new);
    }

    private static UUID parseUserId(String subject) {
        try {
            return UUID.fromString(subject);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new AccountNotAvailableException();
        }
    }
}
