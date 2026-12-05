package com.connecta.backend.meta.service.channel;

import com.connecta.backend.config.MetaHttpProperties;
import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.repository.MetaConnectedAccountRepository;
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
class InstagramChannelClient extends GraphMessagingClient {
    private static final String GRAPH_HOST = "https://graph.instagram.com/";

    private final MetaConnectedAccountRepository accounts;
    private final RestClient graph;

    @Autowired
    InstagramChannelClient(MetaConnectedAccountRepository accounts, TokenCipher cipher, MetaTokenStore tokens,
            MetaProperties properties, MetaHttpProperties http, MessagingMetrics metrics) {
        this(accounts, cipher, tokens, properties, MetaRestClients.timed(http), metrics);
    }

    public InstagramChannelClient(MetaConnectedAccountRepository accounts, TokenCipher cipher, MetaTokenStore tokens,
            MetaProperties properties, RestClient.Builder restClients, MessagingMetrics metrics) {
        super(cipher, tokens, metrics);
        this.accounts = accounts;
        this.graph = restClients.baseUrl(GRAPH_HOST + properties.graphVersion()).build();
    }

    @Override
    public Channel channel() {
        return Channel.INSTAGRAM;
    }

    @Override
    public boolean supports(AttachmentKind kind) {
        return kind != AttachmentKind.FILE && kind != AttachmentKind.LINK;
    }

    @Override
    protected ConnectionToken connectionOf(Conversation conversation) {
        MetaConnectedAccount account =accountOf(conversation);
        return new ConnectionToken(account.getId(), account.getAccessTokenEncrypted(), account.getTokenInvalidAt() == null);
    }

    @Override
    protected RestClient.RequestBodySpec messagesRequest(String accessToken) {
        return graph.post().uri("/me/messages").headers(GraphAuth.bearer(accessToken));
    }

    private MetaConnectedAccount accountOf(Conversation conversation) {
        UUID organizationId = conversation.getOrganization().getId();
        if (conversation.getInstagramAccount() != null) {
            return accounts.findByIdAndOrganizationId(conversation.getInstagramAccount().getId(), organizationId)
                    .orElseThrow(ChannelNotConnectedException::new);
        }
        return onlyAccount(accounts.findByOrganizationIdAndPlatform(organizationId,
                MetaConnectedAccount.PLATFORM_INSTAGRAM, PageRequest.of(0, 2)).getContent());
    }
}
