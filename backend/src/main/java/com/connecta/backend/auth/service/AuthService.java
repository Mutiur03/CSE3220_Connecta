package com.connecta.backend.auth.service;

import com.connecta.backend.auth.dto.ClientInfo;
import com.connecta.backend.auth.dto.LoginRequest;
import com.connecta.backend.auth.dto.RegisterRequest;
import com.connecta.backend.auth.dto.TokenResponse;
import com.connecta.backend.auth.dto.UserResponse;
import com.connecta.backend.auth.service.exception.AccountNotAvailableException;
import com.connecta.backend.auth.service.exception.EmailAlreadyUsedException;
import com.connecta.backend.auth.service.exception.InvalidCredentialsException;
import com.connecta.backend.auth.service.exception.SetupRequiredException;
import com.connecta.backend.auth.service.token.RefreshTokenService;
import com.connecta.backend.auth.service.token.TokenService;
import com.connecta.backend.auth.service.token.exception.InvalidTokenException;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.service.UserService;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    private final UserService users;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final RefreshTokenService refreshTokens;

    private final String dummyHash;

    public AuthService(UserService users, PasswordEncoder passwordEncoder,
            TokenService tokenService, RefreshTokenService refreshTokens) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.refreshTokens = refreshTokens;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    @Transactional
    public UserResponse register(RegisterRequest request) {
        if (!users.ownerExists()) {
            throw new SetupRequiredException();
        }
        String email = User.normalizeEmail(request.email());
        if (users.emailExists(email)) {
            throw new EmailAlreadyUsedException();
        }
        try {
            User user = users.create(Roles.ADMIN, email, passwordEncoder.encode(request.password()), request.fullName());
            return UserResponse.from(user);
        } catch (DataIntegrityViolationException e) {
            throw new EmailAlreadyUsedException();
        }
    }

    @Transactional
    public TokenResponse login(LoginRequest request, ClientInfo client) {
        User user = users.findByEmail(User.normalizeEmail(request.email())).orElse(null);
        if (user == null) {
            passwordEncoder.matches(request.password(), dummyHash);
            throw new InvalidCredentialsException();
        }
        if (!user.isEnabled() || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        return tokensFor(refreshTokens.issue(user, client));
    }

    @Transactional(noRollbackFor = InvalidTokenException.class)
    public TokenResponse refresh(String refreshToken, ClientInfo client) {
        return tokensFor(refreshTokens.rotate(refreshToken, client));
    }

    @Transactional(readOnly = true)
    public UserResponse currentUser(String subject) {
        return users.findEnabledById(parseUserId(subject))
                .map(UserResponse::from)
                .orElseThrow(AccountNotAvailableException::new);
    }

    private static UUID parseUserId(String subject) {
        try {
            return UUID.fromString(subject);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new AccountNotAvailableException();
        }
    }

    @Transactional
    public void logout(String refreshToken) {
        refreshTokens.revoke(refreshToken);
    }

    @Transactional
    public TokenResponse startSession(User user) {
        return tokensFor(refreshTokens.issue(user, ClientInfo.UNKNOWN));
    }

    private TokenResponse tokensFor(RefreshTokenService.Issued issued) {
        User user = issued.user();
        return new TokenResponse(TokenResponse.BEARER, tokenService.createAccessToken(user, issued.sessionId()),
                tokenService.accessTtlSeconds(), issued.rawToken(), UserResponse.from(user));
    }
}
