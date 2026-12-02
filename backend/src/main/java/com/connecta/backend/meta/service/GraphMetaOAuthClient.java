package com.connecta.backend.meta.service;

import com.connecta.backend.config.MetaHttpProperties;
import com.connecta.backend.config.MetaProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriBuilder;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Adapter for Meta's Graph API and the Facebook login dialog (Facebook Login for Business). It holds the app
 * secret and calls Meta from the server only. A failed call is logged with its status, and callers get a
 * {@link MetaAuthorizationFailedException} without Meta's error text.
 */
@Slf4j
@Component
class GraphMetaOAuthClient implements MetaOAuthClient {

    private static final String DIALOG_HOST = "https://www.facebook.com/";
    private static final String GRAPH_HOST = "https://graph.facebook.com/";
    private static final String TOKEN_PATH = "/oauth/access_token";
    private static final String GRANT_FB_EXCHANGE = "fb_exchange_token";
    private static final String ME_PATH = "/me";
    private static final String PAGES_PATH = "/me/accounts";
    private static final String SUBSCRIBED_APPS_PATH = "/{pageId}/subscribed_apps";
    private static final String SUBSCRIBED_FIELDS = "messages,message_echoes,message_reactions,message_edits,"
            + "message_deliveries,message_reads";
    private static final List<String> SUBSCRIBED_FIELD_LIST = Arrays.asList(SUBSCRIBED_FIELDS.split(","));
    /** Stops following /me/accounts paging links after this many pages (25 Pages each by default). */
    static final int MAX_PAGE_LIST_PAGES = 40;
    private static final int HTTPS_PORT = 443;

    private final MetaProperties properties;
    private final RestClient graph;
    private final String graphHost;
    private final Clock clock;

    @Autowired
    GraphMetaOAuthClient(MetaProperties properties, MetaHttpProperties http, Clock clock) {
        this(properties, MetaRestClients.timed(http), clock);
    }

    /** The builder is a parameter so tests can bind a mock server to it; production uses a timed builder. */
    GraphMetaOAuthClient(MetaProperties properties, RestClient.Builder restClients, Clock clock) {
        this.properties = properties;
        this.graph = restClients.baseUrl(GRAPH_HOST + properties.graphVersion()).build();
        this.graphHost = URI.create(GRAPH_HOST).getHost();
        this.clock = clock;
    }

    @Override
    public String authorizationUrl(String state, String redirectUri) {
        return UriComponentsBuilder.fromUriString(DIALOG_HOST + properties.graphVersion() + "/dialog/oauth")
                .queryParam("client_id", properties.appId())
                .queryParam("redirect_uri", redirectUri)
                .queryParam("config_id", properties.configId())
                .queryParam("response_type", "code")
                .queryParam("override_default_response_type", "true")
                .queryParam("state", state)
                .build()
                .encode()
                .toUriString();
    }

    @Override
    public MetaUserToken exchangeCode(String code, String redirectUri) {
        return requestToken(uri -> uri
                .queryParam("client_id", properties.appId())
                .queryParam("client_secret", properties.appSecret())
                .queryParam("redirect_uri", redirectUri)
                .queryParam("code", code));
    }

    @Override
    public MetaUserToken extendToken(String shortLivedToken) {
        return requestToken(uri -> uri
                .queryParam("grant_type", GRANT_FB_EXCHANGE)
                .queryParam("client_id", properties.appId())
                .queryParam("client_secret", properties.appSecret())
                .queryParam("fb_exchange_token", shortLivedToken));
    }

    /** GET with the query Meta documents for these two exchanges; failures are rethrown with a scrubbed cause. */
    private MetaUserToken requestToken(UnaryOperator<UriBuilder> query) {
        TokenResponse body;
        try {
            body = graph.get()
                    .uri(uri -> query.apply(uri.path(TOKEN_PATH)).build())
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(TokenResponse.class);
        } catch (RestClientException e) {
            log.warn("Meta token request failed: {}", e.getClass().getSimpleName());
            throw new MetaAuthorizationFailedException("Meta token request failed", GraphAuth.scrubbed(e));
        }
        if (body == null || body.accessToken() == null || body.accessToken().isBlank()) {
            throw new MetaAuthorizationFailedException("Meta returned no access token");
        }
        return new MetaUserToken(body.accessToken(), expiry(body.expiresIn()));
    }

    /**
     * Every granted Page: follows {@code paging.next} on the Graph host only (the link's token is dropped and sent
     * as a Bearer header), for at most {@link #MAX_PAGE_LIST_PAGES} pages.
     */
    @Override
    public List<MetaPage> listPages(String userAccessToken) {
        PagesResponse body = pageList(() -> graph.get()
                .uri(uri -> uri.path(PAGES_PATH).queryParam("fields", "id,name,access_token").build())
                .headers(GraphAuth.bearer(userAccessToken))
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(PagesResponse.class));
        List<MetaPage> pages = new ArrayList<>();
        for (int read = 1; ; read++) {
            if (body.data() != null) {
                pages.addAll(body.data());
            }
            URI next = nextLink(body);
            if (next == null) {
                return pages;
            }
            if (read == MAX_PAGE_LIST_PAGES) {
                log.warn("Meta page list stopped after {} pages; later Pages are not listed", read);
                return pages;
            }
            body = pageList(() -> graph.get()
                    .uri(next)
                    .headers(GraphAuth.bearer(userAccessToken))
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(PagesResponse.class));
        }
    }

    private static PagesResponse pageList(Supplier<PagesResponse> call) {
        PagesResponse body;
        try {
            body = call.get();
        } catch (RestClientException e) {
            log.warn("Meta page list request failed: {}", e.getClass().getSimpleName());
            throw new MetaAuthorizationFailedException("Meta page list request failed", GraphAuth.scrubbed(e));
        }
        if (body == null) {
            throw new MetaAuthorizationFailedException("Meta returned no page list");
        }
        return body;
    }

    /** The next page link, only when it is https on the Graph host (no userinfo, default port), minus its token. */
    private URI nextLink(PagesResponse body) {
        String next = body.paging() == null ? null : body.paging().next();
        if (next == null || next.isBlank()) {
            return null;
        }
        URI link;
        try {
            link = URI.create(next);
        } catch (IllegalArgumentException e) {
            throw new MetaAuthorizationFailedException("Meta returned an unreadable paging link");
        }
        boolean sameHost = "https".equalsIgnoreCase(link.getScheme()) && graphHost.equalsIgnoreCase(link.getHost())
                && link.getUserInfo() == null && (link.getPort() == -1 || link.getPort() == HTTPS_PORT);
        if (!sameHost) {
            log.warn("Meta page list returned a paging link to an unexpected host; it is not followed");
            throw new MetaAuthorizationFailedException("Meta returned a paging link to an unexpected host");
        }
        return GraphAuth.withoutToken(link);
    }

    @Override
    public void subscribePage(String pageId, String pageAccessToken) {
        SuccessResponse body;
        try {
            body = graph.post()
                    .uri(uri -> uri.path(SUBSCRIBED_APPS_PATH)
                            .queryParam("subscribed_fields", SUBSCRIBED_FIELDS)
                            .build(pageId))
                    .headers(GraphAuth.bearer(pageAccessToken))
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(SuccessResponse.class);
        } catch (RestClientException e) {
            log.warn("Meta page subscribe request failed: {}", e.getClass().getSimpleName());
            throw new MetaAuthorizationFailedException("Meta page subscribe request failed", GraphAuth.scrubbed(e));
        }
        if (body == null || !body.success()) {
            throw new MetaAuthorizationFailedException("Meta did not subscribe the page");
        }
    }

    @Override
    public void unsubscribePage(String pageId, String pageAccessToken) {
        try {
            graph.delete()
                    .uri(SUBSCRIBED_APPS_PATH, pageId)
                    .headers(GraphAuth.bearer(pageAccessToken))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            log.warn("Meta page unsubscribe request failed: {}", e.getClass().getSimpleName());
            throw new MetaAuthorizationFailedException("Meta page unsubscribe request failed", GraphAuth.scrubbed(e));
        }
    }

    @Override
    public boolean isPageSubscribed(String pageId, String pageAccessToken) {
        SubscribedAppsResponse body;
        try {
            body = graph.get()
                    .uri(SUBSCRIBED_APPS_PATH, pageId)
                    .headers(GraphAuth.bearer(pageAccessToken))
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(SubscribedAppsResponse.class);
        } catch (RestClientResponseException e) {
            Integer code = GraphErrors.code(e);
            log.warn("Meta page subscription check failed: status {}, graph code {}", e.getStatusCode().value(),
                    code);
            if (GraphErrors.tokenRejected(code)) {
                throw new ChannelTokenExpiredException();
            }
            throw new MetaAuthorizationFailedException("Meta page subscription check failed", GraphAuth.scrubbed(e));
        } catch (RestClientException e) {
            log.warn("Meta page subscription check failed: {}", e.getClass().getSimpleName());
            throw new MetaAuthorizationFailedException("Meta page subscription check failed", GraphAuth.scrubbed(e));
        }
        return body != null && body.data() != null && body.data().stream()
                .anyMatch(app -> properties.appId().equals(app.id()) && app.subscribedFields() != null
                        && app.subscribedFields().containsAll(SUBSCRIBED_FIELD_LIST));
    }

    @Override
    public String fetchUserId(String userAccessToken) {
        UserResponse body;
        try {
            body = graph.get()
                    .uri(uri -> uri.path(ME_PATH).queryParam("fields", "id").build())
                    .headers(GraphAuth.bearer(userAccessToken))
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(UserResponse.class);
        } catch (RestClientException e) {
            log.warn("Meta user lookup failed: {}", e.getClass().getSimpleName());
            throw new MetaAuthorizationFailedException("Meta user lookup failed", GraphAuth.scrubbed(e));
        }
        if (body == null || body.id() == null || body.id().isBlank()) {
            throw new MetaAuthorizationFailedException("Meta returned no user id");
        }
        return body.id();
    }

    private Instant expiry(Long expiresInSeconds) {
        return expiresInSeconds == null ? null : clock.instant().plusSeconds(expiresInSeconds);
    }

    /** The subset of Meta's token response this flow reads. */
    record TokenResponse(@JsonProperty("access_token") String accessToken,
            @JsonProperty("expires_in") Long expiresIn) {
    }

    /** Meta's /me/accounts response: the Pages the user granted and the link to the next page, if any. */
    record PagesResponse(List<MetaPage> data, Paging paging) {
    }

    record Paging(String next) {
    }

    /** The apps subscribed to a Page (GET /{page-id}/subscribed_apps): each app's id and fields. */
    record SubscribedAppsResponse(List<SubscribedApp> data) {
    }

    record SubscribedApp(String id, @JsonProperty("subscribed_fields") List<String> subscribedFields) {
    }

    /** Meta's /me response: the app-scoped user id. */
    record UserResponse(String id) {
    }

    /** Meta's subscription response. */
    record SuccessResponse(boolean success) {
    }
}
