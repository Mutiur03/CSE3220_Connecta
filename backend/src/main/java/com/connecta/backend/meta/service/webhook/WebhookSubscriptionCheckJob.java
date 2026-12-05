package com.connecta.backend.meta.service.webhook;

import com.connecta.backend.common.service.AdvisoryLockService;
import com.connecta.backend.config.ProfileLookupConfig;
import com.connecta.backend.config.WebhookSubscriptionCheckProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.oauth.InstagramOAuthClient;
import com.connecta.backend.meta.service.oauth.MetaOAuthClient;
import com.connecta.backend.meta.service.oauth.MetaTokenStore;
import com.connecta.backend.meta.service.oauth.TokenCipher;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookSubscriptionCheckJob {
    static final String LOCK = "job:webhook-subscription-check";

    private final MetaOAuthClient pagesClient;
    private final InstagramOAuthClient instagramClient;
    private final MetaTokenStore store;
    private final TokenCipher cipher;
    private final WebhookSubscriptionCheckProperties properties;
    private final Clock clock;
    private final MessagingMetrics metrics;
    private final AdvisoryLockService locks;

    @Async(ProfileLookupConfig.EXECUTOR)
    @EventListener(ApplicationReadyEvent.class)
    public void checkAtStartup() {
        checkAll();
    }

    @Scheduled(fixedDelayString = "${app.meta.subscription-check.interval:6h}",
            initialDelayString = "${app.meta.subscription-check.interval:6h}")
    public void checkAll() {
        if (properties.enabled()) {
            locks.runExclusively(LOCK, this::checkLocked);
        }
    }

    private void checkLocked() {
        List<Connection> connections;
        try {
            connections = Stream.concat(store.validPages().stream().map(Connection::of),
                    store.validAccounts().stream().map(Connection::of)).toList();
        } catch (RuntimeException e) {
            log.warn("Webhook subscription check could not list connections: {}", e.getClass().getSimpleName());
            return;
        }
        int resubscribed = 0;
        int failed = 0;
        for (Connection connection : connections) {
            Outcome outcome = check(connection);
            metrics.subscriptionCheck(outcome.metric);
            if (outcome == Outcome.RESUBSCRIBED) {
                resubscribed++;
            } else if (outcome == Outcome.FAILED || outcome == Outcome.INVALID) {
                failed++;
            }
        }
        log.info("Webhook subscription check: {} connections, {} resubscribed, {} failed", connections.size(),
                resubscribed, failed);
    }

    private Outcome check(Connection connection) {
        try {
            String token = cipher.decrypt(connection.encryptedToken());
            if (isSubscribed(connection, token)) {
                record(connection, null);
                return Outcome.HEALTHY;
            }
            subscribe(connection, token);
            record(connection, null);
            log.info("{} connection {} was not subscribed to webhooks and is resubscribed", connection.channel(),
                    connection.id());
            return Outcome.RESUBSCRIBED;
        } catch (ChannelTokenExpiredException e) {
            markInvalid(connection);
            return Outcome.INVALID;
        } catch (RuntimeException e) {
            log.warn("{} connection {} webhook subscription failed: {}", connection.channel(), connection.id(),
                    e.getClass().getSimpleName());
            record(connection, clock.instant());
            return Outcome.FAILED;
        }
    }

    private boolean isSubscribed(Connection connection, String token) {
        return switch (connection.channel()) {
            case MESSENGER -> pagesClient.isPageSubscribed(connection.externalId(), token);
            case INSTAGRAM -> instagramClient.isSubscribedToWebhooks(connection.externalId(), token);
        };
    }

    private void subscribe(Connection connection, String token) {
        switch (connection.channel()) {
            case MESSENGER -> pagesClient.subscribePage(connection.externalId(), token);
            case INSTAGRAM -> instagramClient.subscribeToWebhooks(connection.externalId(), token);
        }
    }

    private void record(Connection connection, Instant failedAt) {
        if ((failedAt == null) == (connection.failedAt() == null)) {
            return;
        }
        try {
            store.recordWebhookSubscription(connection.channel(), connection.id(), connection.encryptedToken(),
                    failedAt);
        } catch (RuntimeException e) {
            log.warn("Could not record the webhook subscription of {} connection {}: {}", connection.channel(),
                    connection.id(), e.getClass().getSimpleName());
        }
    }

    private void markInvalid(Connection connection) {
        try {
            store.markTokenInvalid(connection.channel(), connection.id(), connection.encryptedToken());
        } catch (RuntimeException e) {
            log.warn("Could not mark {} connection {} invalid: {}", connection.channel(), connection.id(),
                    e.getClass().getSimpleName());
        }
    }

    private enum Outcome {
        HEALTHY(MessagingMetrics.SubscriptionCheck.HEALTHY),
        RESUBSCRIBED(MessagingMetrics.SubscriptionCheck.RESUBSCRIBED),
        INVALID(MessagingMetrics.SubscriptionCheck.INVALID),
        FAILED(MessagingMetrics.SubscriptionCheck.FAILED);

        final MessagingMetrics.SubscriptionCheck metric;

        Outcome(MessagingMetrics.SubscriptionCheck metric) {
            this.metric = metric;
        }
    }

    private record Connection(Channel channel, UUID id, String externalId, String encryptedToken,
            Instant failedAt) {
        static Connection of(MetaConnectedPage page) {
            return new Connection(Channel.MESSENGER, page.getId(), page.getPageId(),
                    page.getPageAccessTokenEncrypted(), page.getWebhookSubscriptionFailedAt());
        }

        static Connection of(MetaConnectedAccount account) {
            return new Connection(Channel.INSTAGRAM, account.getId(), account.getExternalAccountId(),
                    account.getAccessTokenEncrypted(), account.getWebhookSubscriptionFailedAt());
        }
    }
}
