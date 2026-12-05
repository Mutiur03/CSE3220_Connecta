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

/** User accounts. Other features reach users and roles only through this service. */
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

    /** Email must already be normalized. Roles are loaded. */
    @Transactional(readOnly = true)
    public Optional<User> findByEmail(String normalizedEmail) {
        return users.findByEmail(normalizedEmail);
    }

    @Transactional(readOnly = true)
    public Optional<User> findEnabledById(UUID id) {
        return users.findById(id).filter(User::isEnabled);
    }

    /** The role names of an enabled account, read in one transaction (roles load lazily); empty when disabled. */
    @Transactional(readOnly = true)
    public Optional<Set<String>> enabledRoleNames(UUID id) {
        return findEnabledById(id).map(User::getRoleNames);
    }

    /** A seeded role by name. Other features get roles from here, never from the role repository. */
    @Transactional(readOnly = true)
    public Role findRole(String name) {
        return roles.findByName(name).orElseThrow(() -> new RoleNotSeededException(name));
    }

    /** True once the system OWNER exists. Before that the first-run setup is the only way in. */
    @Transactional(readOnly = true)
    public boolean ownerExists() {
        return users.existsByRolesName(Roles.OWNER);
    }

    /** Stores an already-encoded password. Checking the old password is the caller's job. */
    @Transactional
    public void changePasswordHash(User user, String newPasswordHash) {
        user.changePasswordHash(newPasswordHash);
        users.saveAndFlush(user);
    }

    /**
     * Stores a new user holding one global role. Flushes so a concurrent duplicate email surfaces here as
     * a DataIntegrityViolationException and not at commit.
     */
    @Transactional
    public User create(String roleName, String normalizedEmail, String passwordHash, String fullName) {
        User user = new User(normalizedEmail, passwordHash, fullName);
        user.addRole(findRole(roleName));
        return users.saveAndFlush(user);
    }

    /** The system OWNER only: every account, the caller first, then sorted by email. */
    @PreAuthorize("hasRole('" + Roles.OWNER + "')")
    @Transactional(readOnly = true)
    public PageResponse<AdminUserResponse> listAll(UUID callerId, int page, int size) {
        return PageResponse.from(users.findAllCallerFirst(callerId, PageRequest.of(page, size)),
                AdminUserResponse::from);
    }

    /** The system OWNER only. Repeating the current state changes nothing and publishes nothing. */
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

    /**
     * Disables the account and announces it with a {@link UserDisabledEvent}, so sessions are closed. The
     * system OWNER cannot be disabled. Deleting a user does not exist yet; a future delete publishes the
     * same event. Disabling an already disabled user publishes nothing.
     */
    @Transactional
    public User disable(UUID userId) {
        User user = load(userId);
        if (user.hasRole(Roles.OWNER)) {
            throw new UserProtectedException();
        }
        if (user.isEnabled()) {
            user.disable();
            // Flush first: the session revoker clears the persistence context with a bulk update.
            users.saveAndFlush(user);
            events.publishEvent(new UserDisabledEvent(userId));
        }
        return user;
    }

    private User load(UUID userId) {
        return users.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
    }
}
