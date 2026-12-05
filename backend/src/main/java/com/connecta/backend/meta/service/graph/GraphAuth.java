package com.connecta.backend.meta.service.graph;

import com.connecta.backend.meta.service.graph.exception.ScrubbedCauseException;
import java.net.URI;
import java.util.function.Consumer;
import org.springframework.http.HttpHeaders;
import org.springframework.web.util.UriComponentsBuilder;

public final class GraphAuth {
    private static final String TOKEN_PARAM = "access_token";

    private GraphAuth() {
    }

    public static Consumer<HttpHeaders> bearer(String token) {
        return headers -> headers.setBearerAuth(token);
    }

    public static URI withoutToken(URI link) {
        return UriComponentsBuilder.fromUri(link).replaceQueryParam(TOKEN_PARAM).build(true).toUri();
    }

    public static Throwable scrubbed(Throwable cause) {
        return ScrubbedCauseException.of(cause);
    }
}
