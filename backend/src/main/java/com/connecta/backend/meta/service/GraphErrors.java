package com.connecta.backend.meta.service;

import java.util.Set;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/**
 * Reads the Graph error code of a rejected request and tells a token problem or a rate limit from other refusals.
 * The throttle codes are those of Meta's "Rate Limits" page.
 */
final class GraphErrors {

    /** Graph's "invalid OAuth access token" (expired, revoked, or the user changed the password). */
    static final int TOKEN_CODE = 190;
    /** Graph's permission errors: the user removed a permission the call needs. */
    private static final int PERMISSION_CODE_FIRST = 200;
    private static final int PERMISSION_CODE_LAST = 299;
    /** Graph's app-level rate limit: every call of the app is throttled. */
    private static final int APP_THROTTLE_CODE = 4;
    /** User (17), Page with a user token (32) and custom (613) rate limits: one token is throttled. */
    private static final Set<Integer> ACCOUNT_THROTTLE_CODES = Set.of(17, 32, 613);
    /** Business use case limits (80001 Pages, 80002 Instagram, 80006 Messenger, ...): one account is throttled. */
    private static final int BUC_THROTTLE_CODE_FIRST = 80000;
    private static final int BUC_THROTTLE_CODE_LAST = 80014;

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

    /** Whether the code is Graph's app-level rate limit (4). */
    static boolean appThrottled(Integer code) {
        return code != null && code == APP_THROTTLE_CODE;
    }

    /** Whether the code is a rate limit of one token or account (17, 32, 613, 80000 to 80014). */
    static boolean accountThrottled(Integer code) {
        return code != null && (ACCOUNT_THROTTLE_CODES.contains(code)
                || code >= BUC_THROTTLE_CODE_FIRST && code <= BUC_THROTTLE_CODE_LAST);
    }
}
