package com.connecta.backend.meta.service.webhook;

import com.connecta.backend.meta.service.oauth.InstagramOAuthClient;
import com.connecta.backend.meta.service.oauth.exception.MetaAuthorizationFailedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class InstagramWebhookSubscriber {
    private final InstagramOAuthClient client;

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
