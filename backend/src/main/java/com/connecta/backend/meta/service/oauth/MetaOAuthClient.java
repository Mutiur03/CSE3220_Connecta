package com.connecta.backend.meta.service.oauth;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;

public interface MetaOAuthClient {
    List<MetaPage> listPages(String userAccessToken);

    void subscribePage(String pageId, String pageAccessToken);

    void unsubscribePage(String pageId, String pageAccessToken);

    boolean isPageSubscribed(String pageId, String pageAccessToken);

    String fetchUserId(String userAccessToken);

    record MetaPage(String id, String name, @JsonProperty("access_token") String accessToken) {
    }

    String authorizationUrl(String state, String redirectUri);

    MetaUserToken exchangeCode(String code, String redirectUri);

    MetaUserToken extendToken(String shortLivedToken);

    record MetaUserToken(String accessToken, Instant expiresAt) {
    }
}
