package com.connecta.backend.config;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** The committed dashboard must load in Grafana: valid JSON, a uid, and every panel has a query. */
class GrafanaDashboardTests {

    private static final Path DASHBOARD = Path.of("..", "ops", "grafana", "connecta-dashboard.json");

    @Test
    void theDashboardIsValidJsonWithAQueryOnEveryPanel() throws Exception {
        JsonNode dashboard = new ObjectMapper().readTree(Files.readString(DASHBOARD));

        assertFalse(dashboard.path("uid").asString().isBlank());
        for (JsonNode panel : dashboard.path("panels")) {
            if (!"row".equals(panel.path("type").asString())) {
                assertTrue(panel.path("targets").size() > 0, panel.path("title").asString());
            }
        }
    }

    @Test
    void theMessagingPanelsExist() throws Exception {
        String json = Files.readString(DASHBOARD);

        for (String meter : new String[] {"meta_webhook_backlog_age_seconds", "messaging_send_total",
                "meta_sync_duration_seconds_bucket", "meta_token_refresh_total", "meta_graph_backoff_total",
                "executor_queued_tasks"}) {
            assertTrue(json.contains(meter), meter);
        }
    }
}
