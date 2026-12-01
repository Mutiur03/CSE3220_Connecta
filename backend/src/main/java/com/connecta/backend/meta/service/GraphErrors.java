package com.connecta.backend.meta.service;

import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/** Reads the Graph error code of a rejected request and tells a token problem from other refusals. */
final class GraphErrors {

    /** Graph's "invalid OAuth access token" (expired, revoked, or the user changed the password). */
    static final int TOKEN_CODE = 190;
    /** Graph's permission errors: the user removed a permission the call needs. */
    private static final int PERMISSION_CODE_FIRST = 200;
    private static final int PERMISSION_CODE_LAST = 299;

    private GraphErrors() {
    }

    /** The {@code error.code} of the response body, or null when the body has none. */
    static Integer code(RestClientResponseException e) {
        try {
            JsonNode error = e.getResponseBodyAs(JsonNode.class);
            return error == null || !error.path("error").path("code").isNumber() ? null
                    : error.path("error").path("code").asInt();
        } catch (RestClientException unreadable) {
            return null;
        }
    }

    /** Whether the code means the token no longer works for this call, so only a reconnect helps. */
    static boolean tokenRejected(Integer code) {
        return code != null && (code == TOKEN_CODE || code >= PERMISSION_CODE_FIRST && code <= PERMISSION_CODE_LAST);
    }
}
