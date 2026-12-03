package com.connecta.backend.meta.service;

/**
 * The boundary to Instagram's Business Login endpoints (api.instagram.com and graph.instagram.com). The service
 * depends on this interface only, so the HTTP details stay in {@link GraphInstagramOAuthClient}.
 */
public interface InstagramOAuthClient {

    /** The Instagram login URL that starts the authorization, carrying the signed state. */
    String authorizationUrl(String state, String redirectUri);

    /** Trades the code for a short-lived token. */
    MetaOAuthClient.MetaUserToken exchangeCode(String code, String redirectUri);

    /** Trades a short-lived token for a long-lived one (about 60 days). */
    MetaOAuthClient.MetaUserToken extendToken(String shortLivedToken);

    /**
     * Refreshes a long-lived token for another 60 days (GET graph.instagram.com/refresh_access_token). Meta only
     * refreshes a token that is at least 24 hours old and not expired.
     *
     * @throws ChannelTokenExpiredException when Meta rejects the token itself (expired or revoked)
     * @throws MetaAuthorizationFailedException on any other failure
     */
    MetaOAuthClient.MetaUserToken refreshToken(String longLivedToken);

    /** The professional account the long-lived token belongs to. */
    InstagramAccount fetchAccount(String longLivedToken);

    /** Subscribes the app to the account's message webhooks (POST /{id}/subscribed_apps, Bearer token). */
    void subscribeToWebhooks(String accountId, String accessToken);

    /** Removes the app's subscription to the account's webhooks (DELETE /{id}/subscribed_apps, Bearer token). */
    void unsubscribeFromWebhooks(String accountId, String accessToken);

    /**
     * Whether the app already receives the account's message webhooks (GET /{id}/subscribed_apps).
     *
     * @throws ChannelTokenExpiredException when Meta rejects the token itself (expired or revoked)
     * @throws MetaAuthorizationFailedException on any other failure
     */
    boolean isSubscribedToWebhooks(String accountId, String accessToken);

    record InstagramAccount(String userId, String username) {
    }
}
