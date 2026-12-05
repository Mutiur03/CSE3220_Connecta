package com.connecta.backend.meta.service.oauth;

import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.meta.domain.MetaAuthorization;
import com.connecta.backend.meta.repository.MetaAuthorizationRepository;
import com.connecta.backend.meta.service.graph.exception.MetaNotConfiguredException;
import com.connecta.backend.meta.service.oauth.MetaOAuthClient.MetaUserToken;
import com.connecta.backend.meta.service.oauth.OAuthStateSigner.OAuthState;
import com.connecta.backend.meta.service.oauth.exception.MetaAuthorizationDeniedException;
import com.connecta.backend.org.domain.Membership;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.TenantAccessService;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MetaAuthorizationService {
    public static final String CALLBACK_PATH = "/api/meta/oauth/callback";

    private final MetaProperties properties;
    private final OAuthStateSigner states;
    private final MetaOAuthClient meta;
    private final TokenCipher cipher;
    private final TenantAccessService tenants;
    private final ActiveCaller callers;
    private final MetaAuthorizationRepository authorizations;
    private final Clock clock;

    @Transactional(readOnly = true)
    public String startAuthorization(String subject, UUID organizationId) {
        User caller = callers.load(subject);
        tenants.requireRole(organizationId, caller.getId(), Roles.ADMIN);
        requireConfigured();
        String state = states.issue(organizationId, caller.getId(), clock.instant());
        return meta.authorizationUrl(state, redirectUri());
    }

    public MetaAuthorization completeAuthorization(String code, String state) {
        requireConfigured();
        OAuthState verified = states.verify(state, clock.instant());
        User caller = callers.load(verified.userId().toString());
        Membership membership = tenants.requireRole(verified.organizationId(), caller.getId(), Roles.ADMIN);

        if (code == null || code.isBlank()) {
            throw new MetaAuthorizationDeniedException();
        }
        MetaUserToken shortLived = meta.exchangeCode(code, redirectUri());
        MetaUserToken longLived = meta.extendToken(shortLived.accessToken());
        String metaUserId = meta.fetchUserId(longLived.accessToken());
        return save(membership, caller, longLived, metaUserId);
    }

    @Transactional(readOnly = true)
    public Optional<MetaAuthorization> authorization(String subject, UUID organizationId) {
        User caller = callers.load(subject);
        tenants.requireRole(organizationId, caller.getId(), Roles.ADMIN);
        return authorizations.findByOrganizationId(organizationId);
    }

    private MetaAuthorization save(Membership membership, User grantedBy, MetaUserToken token, String metaUserId) {
        MetaAuthorization grant = authorizations.findByOrganizationId(membership.getOrganization().getId())
                .orElseGet(() -> new MetaAuthorization(membership.getOrganization()));
        grant.replaceToken(cipher.encrypt(token.accessToken()), grantedBy, token.expiresAt(), clock.instant());
        grant.recordMetaUser(metaUserId);
        return authorizations.save(grant);
    }

    private void requireConfigured() {
        if (!properties.configured()) {
            throw new MetaNotConfiguredException();
        }
    }

    private String redirectUri() {
        return properties.baseUrl().replaceAll("/+$", "") + CALLBACK_PATH;
    }
}
