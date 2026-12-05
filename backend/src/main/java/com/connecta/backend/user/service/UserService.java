package com.connecta.backend.user.service;

import com.connecta.backend.common.dto.PageResponse;
import com.connecta.backend.user.dto.AdminUserResponse;
import lombok.RequiredArgsConstructor;
import com.connecta.backend.user.domain.Role;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.repository.RoleRepository;
import com.connecta.backend.user.repository.UserRepository;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.connecta.backend.user.service.exception.RoleNotSeededException;
import com.connecta.backend.user.service.exception.UserProtectedException;
import com.connecta.backend.user.service.exception.UserNotFoundException;

@Service
@RequiredArgsConstructor
public class UserService {
    private final UserRepository users;
    private final RoleRepository roles;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public boolean emailExists(String normalizedEmail) {
        return users.existsByEmail(normalizedEmail);
    }

    @Transactional(readOnly = true)
    public Optional<User> findByEmail(String normalizedEmail) {
        return users.findByEmail(normalizedEmail);
    }

    @Transactional(readOnly = true)
    public Optional<User> findEnabledById(UUID id) {
        return users.findById(id).filter(User::isEnabled);
    }

    @Transactional(readOnly = true)
    public Optional<Set<String>> enabledRoleNames(UUID id) {
        return findEnabledById(id).map(User::getRoleNames);
    }

    @Transactional(readOnly = true)
    public Role findRole(String name) {
        return roles.findByName(name).orElseThrow(() -> new RoleNotSeededException(name));
    }

    @Transactional(readOnly = true)
    public boolean ownerExists() {
        return users.existsByRolesName(Roles.OWNER);
    }

    @Transactional
    public void changePasswordHash(User user, String newPasswordHash) {
        user.changePasswordHash(newPasswordHash);
        users.saveAndFlush(user);
    }

    @Transactional
    public User create(String roleName, String normalizedEmail, String passwordHash, String fullName) {
        User user = new User(normalizedEmail, passwordHash, fullName);
        user.addRole(findRole(roleName));
        return users.saveAndFlush(user);
    }

    @PreAuthorize("hasRole('" + Roles.OWNER + "')")
    @Transactional(readOnly = true)
    public PageResponse<AdminUserResponse> listAll(UUID callerId, int page, int size) {
        return PageResponse.from(users.findAllCallerFirst(callerId, PageRequest.of(page, size)),
                AdminUserResponse::from);
    }

    @PreAuthorize("hasRole('" + Roles.OWNER + "')")
    @Transactional
    public AdminUserResponse changeEnabled(UUID userId, boolean enabled) {
        return AdminUserResponse.from(enabled ? enable(userId) : disable(userId));
    }

    @Transactional
    public User enable(UUID userId) {
        User user = load(userId);
        if (!user.isEnabled()) {
            user.enable();
            users.saveAndFlush(user);
            events.publishEvent(new UserEnabledEvent(userId));
        }
        return user;
    }

    @Transactional
    public User disable(UUID userId) {
        User user = load(userId);
        if (user.hasRole(Roles.OWNER)) {
            throw new UserProtectedException();
        }
        if (user.isEnabled()) {
            user.disable();

            users.saveAndFlush(user);
            events.publishEvent(new UserDisabledEvent(userId));
        }
        return user;
    }

    private User load(UUID userId) {
        return users.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
    }
}
