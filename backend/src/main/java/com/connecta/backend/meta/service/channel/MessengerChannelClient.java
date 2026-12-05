package com.connecta.backend.meta.service.channel;

import com.connecta.backend.config.MetaHttpProperties;
import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.meta.repository.MetaConnectedPageRepository;
import com.connecta.backend.meta.service.channel.exception.ChannelNotConnectedException;
import com.connecta.backend.meta.service.graph.GraphAuth;
import com.connecta.backend.meta.service.graph.GraphMessagingClient;
import com.connecta.backend.meta.service.graph.MetaRestClients;
import com.connecta.backend.meta.service.oauth.MetaTokenStore;
import com.connecta.backend.meta.service.oauth.TokenCipher;
import com.connecta.backend.meta.service.webhook.MessagingMetrics;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class MessengerChannelClient extends GraphMessagingClient {
    private final MetaConnectedPageRepository pages;
    private final RestClient graph;

    @Autowired
    MessengerChannelClient(MetaConnectedPageRepository pages, TokenCipher cipher, MetaTokenStore tokens,
            MetaProperties properties, MetaHttpProperties http, MessagingMetrics metrics) {
        this(pages, cipher, tokens, properties, MetaRestClients.timed(http), metrics);
    }

    public MessengerChannelClient(MetaConnectedPageRepository pages, TokenCipher cipher, MetaTokenStore tokens,
            MetaProperties properties, RestClient.Builder restClients, MessagingMetrics metrics) {
        super(cipher, tokens, metrics);
        this.pages = pages;
        this.graph = restClients.baseUrl(properties.graphBaseUrl() + properties.graphVersion()).build();
    }

    @Override
    public Channel channel() {
        return Channel.MESSENGER;
    }

    @Override
    public boolean supports(AttachmentKind kind) {
        return kind != AttachmentKind.LINK;
    }

    @Override
    protected ConnectionToken connectionOf(Conversation conversation) {
        MetaConnectedPage page = pageOf(conversation);
        return new ConnectionToken(page.getId(), page.getPageAccessTokenEncrypted(), page.getTokenInvalidAt() == null);
    }

    @Override
    protected RestClient.RequestBodySpec messagesRequest(String accessToken) {
        return graph.post().uri("/me/messages").headers(GraphAuth.bearer(accessToken));
    }

    private MetaConnectedPage pageOf(Conversation conversation) {
        UUID organizationId = conversation.getOrganization().getId();
        if (conversation.getMetaPage() != null) {
            return pages.findByIdAndOrganizationId(conversation.getMetaPage().getId(), organizationId)
                    .orElseThrow(ChannelNotConnectedException::new);
        }
        return onlyAccount(pages.findByOrganizationId(organizationId, PageRequest.of(0, 2)).getContent());
    }
}
