package com.connecta.backend.meta.service.history;

import com.connecta.backend.config.HistoryImportProperties;
import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.service.graph.GraphRateLimiter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
class MessengerHistoryClient extends GraphHistoryClient {
    private static final String GRAPH_HOST = "https://graph.facebook.com/";

    @Autowired
    MessengerHistoryClient(MetaProperties meta, HistoryImportProperties limits, GraphRateLimiter rateLimiter) {
        this(meta, limits, timedBuilder(limits), rateLimiter);
    }

    MessengerHistoryClient(MetaProperties meta, HistoryImportProperties limits, RestClient.Builder restClients,
            GraphRateLimiter rateLimiter) {
        super(restClients, GRAPH_HOST, meta.graphVersion(), limits, rateLimiter);
    }

    @Override
    public Channel channel() {
        return Channel.MESSENGER;
    }

    @Override
    protected WebhookObject object() {
        return WebhookObject.PAGE;
    }

    @Override
    protected String platform() {
        return "messenger";
    }
}
