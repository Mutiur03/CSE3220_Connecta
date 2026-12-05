package com.connecta.backend.meta.service.graph;

import com.connecta.backend.config.MetaHttpProperties;
import java.net.http.HttpClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

public final class MetaRestClients {
    private MetaRestClients() {
    }

    public static RestClient.Builder timed(MetaHttpProperties http) {
        return RestClient.builder().requestFactory(requestFactory(http));
    }

    static JdkClientHttpRequestFactory requestFactory(MetaHttpProperties http) {
        HttpClient client = HttpClient.newBuilder().connectTimeout(http.connectTimeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(http.readTimeout());
        return factory;
    }
}
