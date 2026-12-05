package com.connecta.backend.meta.service.oauth;

import com.connecta.backend.config.InstagramProperties;
import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.repository.MetaConnectedAccountRepository;
import com.connecta.backend.meta.service.channel.exception.ChannelConnectionNotFoundException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.graph.exception.MetaNotConfiguredException;
import com.connecta.backend.meta.service.oauth.InstagramOAuthClient.InstagramAccount;
import com.connecta.backend.meta.service.oauth.MetaOAuthClient.MetaUserToken;
import com.connecta.backend.meta.service.oauth.OAuthStateSigner.OAuthState;
import com.connecta.backend.meta.service.oauth.exception.MetaAuthorizationDeniedException;
import com.connecta.backend.meta.service.oauth.exception.MetaAuthorizationFailedException;
import com.connecta.backend.meta.service.oauth.exception.TokenDecryptionException;
import com.connecta.backend.meta.service.webhook.InstagramWebhookSubscriber;
import com.connecta.backend.org.domain.Membership;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.TenantAccessService;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class InstagramConnectService {
    public static final String CALLBACK_PATH = "/api/meta/instagram/callback";

    private final MetaProperties meta;
    private final InstagramProperties instagram;
    private final OAuthStateSigner states;
    private final InstagramOAuthClient client;
    private final TokenCipher cipher;
    private final TenantAccessService tenants;
    private final ActiveCaller callers;
    private final MetaConnectedAccountRepository accounts;
    private final Clock clock;
    private final ApplicationEventPublisher publisher;
    private final InstagramWebhookSubscriber webhooks;

    @Transactional(readOnly = true)
    public String startConnection(String subject, UUID organizationId) {
        User caller = callers.load(subject);
        tenants.requireRole(organizationId, caller.getId(), Roles.ADMIN);
        requireConfigured();
        String state = states.issue(organizationId, caller.getId(), clock.instant());
        return client.authorizationUrl(state, redirectUri());
    }

    public MetaConnectedAccount completeConnection(String code, String state) {
        requireConfigured();
        OAuthState verified = states.verify(state, clock.instant());
        User caller = callers.load(verified.userId().toString());
        Membership membership = tenants.requireRole(verified.organizationId(), caller.getId(), Roles.ADMIN);

        if (code == null || code.isBlank()) {
            throw new MetaAuthorizationDeniedException();
        }
        MetaUserToken shortLived = client.exchangeCode(code, redirectUri());
        MetaUserToken longLived = client.extendToken(shortLived.accessToken());
        InstagramAccount account = client.fetchAccount(longLived.accessToken());
        boolean subscribed = webhooks.subscribe(account.userId(), longLived.accessToken());
        return save(membership, caller, account, longLived, subscribed);
    }

    @Transactional(readOnly = true)
    public Page<MetaConnectedAccount> connections(String subject, UUID organizationId, Pageable pageable) {
        User caller = callers.load(subject);
        tenants.requireRole(organizationId, caller.getId(), Roles.ADMIN);
        return accounts.findByOrganizationIdAndPlatform(organizationId, MetaConnectedAccount.PLATFORM_INSTAGRAM,
                pageable);
    }

    public void disconnect(String subject, UUID organizationId, UUID connectionId) {
        User caller = callers.load(subject);
        tenants.requireRole(organizationId, caller.getId(), Roles.ADMIN);
        MetaConnectedAccount account = accounts.findByIdAndOrganizationId(connectionId, organizationId)
                .orElseThrow(ChannelConnectionNotFoundException::new);
        if (accounts.findAllByPlatformAndExternalAccountId(MetaConnectedAccount.PLATFORM_INSTAGRAM,
                account.getExternalAccountId()).size() == 1) {
            try {
                client.unsubscribeFromWebhooks(account.getExternalAccountId(),
                        cipher.decrypt(account.getAccessTokenEncrypted()));
            } catch (MetaAuthorizationFailedException | ChannelTokenExpiredException | TokenDecryptionException e) {
                log.warn("Instagram account {} disconnected without a Meta unsubscribe: {}", account.getId(),
                        e.getClass().getSimpleName());
            }
        }
        accounts.delete(account);
    }

    private MetaConnectedAccount save(Membership membership, User grantedBy, InstagramAccount account,
            MetaUserToken token, boolean subscribed) {
        UUID organizationId = membership.getOrganization().getId();
        MetaConnectedAccount row = accounts.findByOrganizationIdAndPlatformAndExternalAccountId(
                        organizationId, MetaConnectedAccount.PLATFORM_INSTAGRAM, account.userId())
                .orElseGet(() -> new MetaConnectedAccount(membership.getOrganization(),
                        MetaConnectedAccount.PLATFORM_INSTAGRAM, account.userId()));
        row.refresh(account.username(), cipher.encrypt(token.accessToken()), token.expiresAt(), grantedBy,
                clock.instant());
        row.recordWebhookSubscription(subscribed ? null : clock.instant());
        MetaConnectedAccount saved = accounts.save(row);
        publisher.publishEvent(new ChannelConnectedEvent(Channel.INSTAGRAM, saved.getId()));
        return saved;
    }

    private void requireConfigured() {
        if (!instagram.configured() || isBlank(meta.appSecret()) || isBlank(meta.baseUrl())) {
            throw new MetaNotConfiguredException();
        }
    }

    private String redirectUri() {
        return meta.baseUrl().replaceAll("/+$", "") + CALLBACK_PATH;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
