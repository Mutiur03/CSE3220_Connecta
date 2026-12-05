package com.connecta.backend.meta.service.oauth;

public interface InstagramOAuthClient {
    String authorizationUrl(String state, String redirectUri);

    MetaOAuthClient.MetaUserToken exchangeCode(String code, String redirectUri);

    MetaOAuthClient.MetaUserToken extendToken(String shortLivedToken);

    MetaOAuthClient.MetaUserToken refreshToken(String longLivedToken);

    InstagramAccount fetchAccount(String longLivedToken);

    void subscribeToWebhooks(String accountId, String accessToken);

    void unsubscribeFromWebhooks(String accountId, String accessToken);

    boolean isSubscribedToWebhooks(String accountId, String accessToken);

    record InstagramAccount(String userId, String username) {
    }
}
