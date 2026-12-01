package com.connecta.backend.meta.service;

import com.connecta.backend.config.MetaHttpProperties;
import java.net.http.HttpClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * RestClient builders for the Meta send and login adapters, with the configured connect and read timeout. The JDK
 * client is used on purpose: it reports a refused or timed-out connection ({@link java.net.ConnectException},
 * {@link java.net.http.HttpConnectTimeoutException}) apart from a timeout while waiting for the answer
 * ({@link java.net.http.HttpTimeoutException}), which {@link GraphMessagingClient} needs to tell a certain failure
 * from an unknown outcome.
 */
final class MetaRestClients {

    private MetaRestClients() {
    }

    static RestClient.Builder timed(MetaHttpProperties http) {
        return RestClient.builder().requestFactory(requestFactory(http));
    }

    /**
     * Spring measures the read timeout from the start of the exchange, so it also bounds connecting: keep it above
     * the connect timeout, or a slow connect is reported as an unknown outcome (the safe side).
     */
    static JdkClientHttpRequestFactory requestFactory(MetaHttpProperties http) {
        HttpClient client = HttpClient.newBuilder().connectTimeout(http.connectTimeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(http.readTimeout());
        return factory;
    }
}
