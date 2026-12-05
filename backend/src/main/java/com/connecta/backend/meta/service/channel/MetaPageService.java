package com.connecta.backend.meta.service.channel;

import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.domain.MetaAuthorization;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.meta.repository.MetaAuthorizationRepository;
import com.connecta.backend.meta.repository.MetaConnectedPageRepository;
import com.connecta.backend.meta.service.channel.exception.ChannelConnectionNotFoundException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.graph.exception.MetaNotConfiguredException;
import com.connecta.backend.meta.service.oauth.ChannelConnectedEvent;
import com.connecta.backend.meta.service.oauth.MetaAvailablePage;
import com.connecta.backend.meta.service.oauth.MetaOAuthClient.MetaPage;
import com.connecta.backend.meta.service.oauth.MetaOAuthClient;
import com.connecta.backend.meta.service.oauth.TokenCipher;
import com.connecta.backend.meta.service.oauth.exception.MetaAuthorizationFailedException;
import com.connecta.backend.meta.service.oauth.exception.MetaPageNotAllowedException;
import com.connecta.backend.meta.service.oauth.exception.TokenDecryptionException;
import com.connecta.backend.org.domain.Membership;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.TenantAccessService;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class MetaPageService {
    private static final Sort BY_NAME = Sort.by("pageName").ascending().and(Sort.by("id"));

    private final MetaProperties properties;
    private final MetaAuthorizationRepository authorizations;
    private final MetaConnectedPageRepository pages;
    private final MetaOAuthClient meta;
    private final TokenCipher cipher;
    private final TenantAccessService tenants;
    private final ActiveCaller callers;
    private final Clock clock;
    private final ApplicationEventPublisher publisher;

    @Transactional(readOnly = true)
    public Page<MetaConnectedPage> connectedPages(String subject, UUID organizationId, int page, int size) {
        User caller = callers.load(subject);
        tenants.requireRole(organizationId, caller.getId(), Roles.ADMIN);
        return pages.findByOrganizationId(organizationId, PageRequest.of(page, size, BY_NAME));
    }

    @Transactional(readOnly = true)
    public List<MetaAvailablePage> availablePages(String subject, UUID organizationId) {
        User caller = callers.load(subject);
        tenants.requireRole(organizationId, caller.getId(), Roles.ADMIN);
        requireConfigured();
        if (authorizations.findByOrganizationId(organizationId).isEmpty()) {
            return List.of();
        }
        Set<String> connected = pages.findByOrganizationId(organizationId, Pageable.unpaged()).stream()
                .map(MetaConnectedPage::getPageId)
                .collect(Collectors.toSet());
        return grantedPages(organizationId).values().stream()
                .map(page -> new MetaAvailablePage(page.id(), page.name(), connected.contains(page.id())))
                .sorted(Comparator.comparing(MetaAvailablePage::name).thenComparing(MetaAvailablePage::pageId))
                .toList();
    }

    public List<MetaConnectedPage> connect(String subject, UUID organizationId, Collection<String> pageIds) {
        User caller = callers.load(subject);
        Membership membership = tenants.requireRole(organizationId, caller.getId(), Roles.ADMIN);
        requireConfigured();

        Set<String> wanted = new LinkedHashSet<>(pageIds);
        Map<String, MetaPage> granted = grantedPages(organizationId);
        if (!granted.keySet().containsAll(wanted)) {
            throw new MetaPageNotAllowedException();
        }
        subscribeAll(wanted, granted);
        Instant now = clock.instant();
        return wanted.stream()
                .map(pageId -> save(membership.getOrganization(), caller, granted.get(pageId), now))
                .toList();
    }

    private void subscribeAll(Set<String> pageIds, Map<String, MetaPage> granted) {
        List<String> subscribed = new ArrayList<>();
        try {
            for (String pageId : pageIds) {
                meta.subscribePage(pageId, granted.get(pageId).accessToken());
                subscribed.add(pageId);
            }
        } catch (RuntimeException failure) {
            subscribed.forEach(pageId -> unsubscribeUnused(granted.get(pageId), failure));
            throw failure;
        }
    }

    private void unsubscribeUnused(MetaPage page, RuntimeException failure) {
        try {
            if (pages.findAllByPageId(page.id()).isEmpty()) {
                meta.unsubscribePage(page.id(), page.accessToken());
            }
        } catch (RuntimeException cleanup) {
            log.warn("Page {} stays subscribed at Meta after a failed connect: {}", page.id(),
                    cleanup.getClass().getSimpleName());
            failure.addSuppressed(cleanup);
        }
    }

    public void disconnect(String subject, UUID organizationId, UUID connectionId) {
        User caller = callers.load(subject);
        tenants.requireRole(organizationId, caller.getId(), Roles.ADMIN);
        MetaConnectedPage page = pages.findByIdAndOrganizationId(connectionId, organizationId)
                .orElseThrow(ChannelConnectionNotFoundException::new);
        if (pages.findAllByPageId(page.getPageId()).size() == 1) {
            try {
                meta.unsubscribePage(page.getPageId(), cipher.decrypt(page.getPageAccessTokenEncrypted()));
            } catch (MetaAuthorizationFailedException | ChannelTokenExpiredException | TokenDecryptionException e) {
                log.warn("Page {} disconnected without a Meta unsubscribe: {}", page.getId(),
                        e.getClass().getSimpleName());
            }
        }
        pages.delete(page);
    }

    private Map<String, MetaPage> grantedPages(UUID organizationId) {
        MetaAuthorization grant = authorizations.findByOrganizationId(organizationId)
                .orElseThrow(MetaPageNotAllowedException::new);
        String userToken = cipher.decrypt(grant.getAccessTokenEncrypted());
        return meta.listPages(userToken).stream()
                .collect(Collectors.toMap(MetaPage::id, Function.identity()));
    }

    private MetaConnectedPage save(Organization organization, User grantedBy, MetaPage page, Instant now) {
        MetaConnectedPage connected = pages.findByOrganizationIdAndPageId(organization.getId(), page.id())
                .orElseGet(() -> new MetaConnectedPage(organization, page.id()));
        connected.replace(page.name(), cipher.encrypt(page.accessToken()), grantedBy, now);
        MetaConnectedPage saved = pages.save(connected);
        publisher.publishEvent(new ChannelConnectedEvent(Channel.MESSENGER, saved.getId()));
        return saved;
    }

    private void requireConfigured() {
        if (!properties.configured()) {
            throw new MetaNotConfiguredException();
        }
    }
}
