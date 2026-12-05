package com.connecta.backend.meta.service.history;

import com.connecta.backend.config.HistoryImportProperties;
import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.service.graph.GraphRateLimiter;
import com.connecta.backend.meta.service.webhook.NormalizedAttachment;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

@Component
class InstagramHistoryClient extends GraphHistoryClient {
    private static final String GRAPH_HOST = "https://graph.instagram.com/";
    private static final String SHARES = "shares";

    @Autowired
    InstagramHistoryClient(MetaProperties meta, HistoryImportProperties limits, GraphRateLimiter rateLimiter) {
        this(meta, limits, timedBuilder(limits), rateLimiter);
    }

    InstagramHistoryClient(MetaProperties meta, HistoryImportProperties limits, RestClient.Builder restClients,
            GraphRateLimiter rateLimiter) {
        super(restClients, GRAPH_HOST, meta.graphVersion(), limits, rateLimiter);
    }

    @Override
    public Channel channel() {
        return Channel.INSTAGRAM;
    }

    @Override
    protected WebhookObject object() {
        return WebhookObject.INSTAGRAM;
    }

    @Override
    protected String platform() {
        return "instagram";
    }

    @Override
    protected List<NormalizedAttachment> linksOf(String messageId, GraphReader graph) {
        List<NormalizedAttachment> links = new ArrayList<>();
        for (JsonNode share : graph.get("/{id}?fields={fields}", messageId, SHARES).path(SHARES).path("data")) {
            NormalizedAttachment.link(share.path("link").asText(""), NormalizedAttachment.SHARED_POST)
                    .ifPresent(links::add);
        }
        return links;
    }
}
