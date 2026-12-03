package com.connecta.backend.meta.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Subscribes an Instagram account to the app's message webhooks at connect; without it Instagram sends no live
 * events. A failure never reaches the caller: it is logged at WARN with the account id and the reason, never the
 * token, and reported as {@code false} so the connect can record it. {@link WebhookSubscriptionCheckJob} retries
 * later.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InstagramWebhookSubscriber {

    private final InstagramOAuthClient client;

    /** Subscribes the account; true when Meta confirmed it, false (logged) when it failed. */
    public boolean subscribe(String accountId, String accessToken) {
        try {
            client.subscribeToWebhooks(accountId, accessToken);
            return true;
        } catch (MetaAuthorizationFailedException e) {
            log.warn("Instagram account {} is not subscribed to webhooks: {}", accountId, e.getMessage());
            return false;
        }
    }
}
