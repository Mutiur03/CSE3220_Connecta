package com.connecta.backend.meta.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpHeaders;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

/**
 * Reads Graph's usage headers (documented in Meta's "Rate Limits" page). {@code X-App-Usage} is one JSON object of
 * whole percentages ({@code call_count}, {@code total_time}, {@code total_cputime}) for the app.
 * {@code X-Business-Use-Case-Usage} maps each business object id to a list of the same percentages per use case
 * (messenger, instagram, pages, ...) plus {@code estimated_time_to_regain_access} in minutes. A missing or
 * unreadable header reads as no usage: it never fails a request.
 */
final class GraphUsage {

    static final String APP_USAGE = "X-App-Usage";
    static final String BUSINESS_USE_CASE_USAGE = "X-Business-Use-Case-Usage";
    private static final String[] PERCENT_FIELDS = {"call_count", "total_time", "total_cputime"};
    private static final String REGAIN_MINUTES = "estimated_time_to_regain_access";

    private GraphUsage() {
    }

    /** The highest app usage percentage, or 0. */
    static int appPercent(HttpHeaders headers) {
        return highestPercent(header(headers, APP_USAGE));
    }

    /** The highest business use case percentage over every object and use case, or 0. */
    static int accountPercent(HttpHeaders headers) {
        int highest = 0;
        for (JsonNode usage : useCases(headers)) {
            highest = Math.max(highest, highestPercent(usage));
        }
        return highest;
    }

    /** The longest {@code estimated_time_to_regain_access}, or null when no use case is blocked. */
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
