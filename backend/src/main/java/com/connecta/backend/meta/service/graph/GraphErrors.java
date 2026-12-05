package com.connecta.backend.meta.service.graph;

import java.util.Set;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

public final class GraphErrors {
    static final int TOKEN_CODE = 190;

    private static final int PERMISSION_CODE_FIRST = 200;
    private static final int PERMISSION_CODE_LAST = 299;

    private static final int APP_THROTTLE_CODE = 4;

    private static final Set<Integer> ACCOUNT_THROTTLE_CODES = Set.of(17, 32, 613);

    private static final int BUC_THROTTLE_CODE_FIRST = 80000;
    private static final int BUC_THROTTLE_CODE_LAST = 80014;

    private GraphErrors() {
    }

    public static Integer code(RestClientResponseException e) {
        try {
            JsonNode error = e.getResponseBodyAs(JsonNode.class);
            return error == null || !error.path("error").path("code").isNumber() ? null
                    : error.path("error").path("code").asInt();
        } catch (RestClientException unreadable) {
            return null;
        }
    }

    public static boolean tokenRejected(Integer code) {
        return code != null && (code == TOKEN_CODE || code >= PERMISSION_CODE_FIRST && code <= PERMISSION_CODE_LAST);
    }

    static boolean appThrottled(Integer code) {
        return code != null && code == APP_THROTTLE_CODE;
    }

    static boolean accountThrottled(Integer code) {
        return code != null && (ACCOUNT_THROTTLE_CODES.contains(code)
                || code >= BUC_THROTTLE_CODE_FIRST && code <= BUC_THROTTLE_CODE_LAST);
    }
}
