package com.connecta.backend.meta.service;

import com.connecta.backend.config.MetaHttpProperties;
import java.net.http.HttpClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

final class MetaRestClients {
    private MetaRestClients() {
    }

    static RestClient.Builder timed(MetaHttpProperties http) {
        return RestClient.builder().requestFactory(requestFactory(http));
    }

    static JdkClientHttpRequestFactory requestFactory(MetaHttpProperties http) {
        HttpClient client = HttpClient.newBuilder().connectTimeout(http.connectTimeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(http.readTimeout());
        return factory;
    }
}
