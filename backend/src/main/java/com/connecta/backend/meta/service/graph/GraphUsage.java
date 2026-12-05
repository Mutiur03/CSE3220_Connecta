package com.connecta.backend.meta.service.graph;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpHeaders;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

final class GraphUsage {
    static final String APP_USAGE = "X-App-Usage";
    static final String BUSINESS_USE_CASE_USAGE = "X-Business-Use-Case-Usage";
    private static final String[] PERCENT_FIELDS = {"call_count", "total_time", "total_cputime"};
    private static final String REGAIN_MINUTES = "estimated_time_to_regain_access";

    private GraphUsage() {
    }

    static int appPercent(HttpHeaders headers) {
        return highestPercent(header(headers, APP_USAGE));
    }

    static int accountPercent(HttpHeaders headers) {
        int highest = 0;
        for (JsonNode usage : useCases(headers)) {
            highest = Math.max(highest, highestPercent(usage));
        }
        return highest;
    }

    static Duration regainTime(HttpHeaders headers) {
        int minutes = 0;
        for (JsonNode usage : useCases(headers)) {
            minutes = Math.max(minutes, usage.path(REGAIN_MINUTES).asInt(0));
        }
        return minutes > 0 ? Duration.ofMinutes(minutes) : null;
    }

    private static Iterable<JsonNode> useCases(HttpHeaders headers) {
        JsonNode byObject = header(headers, BUSINESS_USE_CASE_USAGE);
        List<JsonNode> all = new ArrayList<>();
        for (JsonNode perObject : byObject) {
            if (perObject.isArray()) {
                perObject.forEach(all::add);
            } else if (perObject.isObject()) {
                all.add(perObject);
            }
        }
        return all;
    }

    private static int highestPercent(JsonNode usage) {
        int highest = 0;
        for (String field : PERCENT_FIELDS) {
            highest = Math.max(highest, usage.path(field).asInt(0));
        }
        return highest;
    }

    private static JsonNode header(HttpHeaders headers, String name) {
        String value = headers == null ? null : headers.getFirst(name);
        if (value == null || value.isBlank()) {
            return MissingNode.getInstance();
        }
        try {
            JsonNode node = JsonMapper.shared().readTree(value);
            return node.isObject() ? node : MissingNode.getInstance();
        } catch (JacksonException e) {
            return MissingNode.getInstance();
        }
    }
}
