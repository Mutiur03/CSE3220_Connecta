package com.connecta.backend.meta.service.profile;

import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.config.ProfileLookupProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.service.conversation.ProfileTarget;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.repository.MetaConnectedAccountRepository;
import com.connecta.backend.meta.service.channel.exception.ChannelNotConnectedException;
import com.connecta.backend.meta.service.graph.GraphAuth;
import com.connecta.backend.meta.service.graph.GraphMessagingClient;
import com.connecta.backend.meta.service.oauth.TokenCipher;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
class InstagramCustomerProfileClient extends GraphCustomerProfileClient {
    private static final String GRAPH_HOST = "https://graph.instagram.com/";

    private final MetaConnectedAccountRepository accounts;
    private final TokenCipher cipher;
    private final RestClient graph;

    @Autowired
    InstagramCustomerProfileClient(MetaConnectedAccountRepository accounts, TokenCipher cipher,
            MetaProperties properties, ProfileLookupProperties lookup) {
        this(accounts, cipher, properties,
                RestClient.builder().requestFactory(MessengerCustomerProfileClient.timeouts(lookup)));
    }

    InstagramCustomerProfileClient(MetaConnectedAccountRepository accounts, TokenCipher cipher,
            MetaProperties properties, RestClient.Builder restClients) {
        this.accounts = accounts;
        this.cipher = cipher;
        this.graph = restClients.baseUrl(GRAPH_HOST + properties.graphVersion()).build();
    }

    @Override
    public Channel channel() {
        return Channel.INSTAGRAM;
    }

    @Override
    public Optional<CustomerProfile> fetchProfile(ProfileTarget customer) {
        String token = cipher.decrypt(accountOf(customer).getAccessTokenEncrypted());
        return get(graph.get().uri(uri -> uri.path("/{igsid}").queryParam("fields", "name,username,profile_pic")
                .build(customer.externalId())).headers(GraphAuth.bearer(token)))
                .flatMap(profile -> profileOf(firstNonBlank(profile.name(), profile.username()),
                        profile.profilePic()));
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return null;
    }

    private MetaConnectedAccount accountOf(ProfileTarget customer) {
        if (customer.instagramAccountId() != null) {
            return accounts.findByIdAndOrganizationId(customer.instagramAccountId(), customer.organizationId())
                    .orElseThrow(ChannelNotConnectedException::new);
        }
        return GraphMessagingClient.onlyAccount(accounts.findByOrganizationIdAndPlatform(customer.organizationId(),
                MetaConnectedAccount.PLATFORM_INSTAGRAM, PageRequest.of(0, 2)).getContent());
    }
}
