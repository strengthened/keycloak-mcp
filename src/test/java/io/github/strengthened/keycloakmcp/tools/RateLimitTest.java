package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.keycloak.admin.client.Keycloak;

import io.github.strengthened.keycloakmcp.McpClients;
import io.github.strengthened.keycloakmcp.observability.MetricsEndpointTest;
import io.github.strengthened.keycloakmcp.tools.ClientSecretToolsTest.LogCapture;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/** With 2 calls per hour, a user's third tool call is refused before it reaches Keycloak; other users keep theirs. */
@QuarkusTest
@TestProfile(RateLimitProfile.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RateLimitTest {

    @Inject
    Keycloak keycloak;

    @AfterEach
    void deleteThrowawayUsers() {
        keycloak.realm("acme").users().searchByUsername("tmp-rl-", false)
                .forEach(user -> keycloak.realm("acme").users().delete(user.getId()).close());
    }

    @Test
    @Order(1)
    void theThirdCallIsRefusedAndChangesNothing() throws Exception {
        McpStreamableTestClient client = McpClients.connected(McpClients.ADMIN_USER);
        // Separate batches: calls in one batch run in no set order
        client.when().toolsCall("getRealm", Map.of("realm", "acme"), r -> assertFalse(r.isError(), text(r)))
                .thenAssertResults();
        client.when().toolsCall("getRealm", Map.of("realm", "acme"), r -> assertFalse(r.isError(), text(r)))
                .thenAssertResults();
        String username = "tmp-rl-" + UUID.randomUUID();
        List<String> lines;
        try (LogCapture capture = new LogCapture()) {
            client.when().toolsCall("createUser", Map.of("realm", "acme", "username", username), r -> {
                assertTrue(r.isError(), text(r));
                assertTrue(text(r).matches("Too many tool calls: the limit is 2 per 3600 s for each user\\."
                        + " Retry in (1800|1799) s\\. Nothing was changed\\."), text(r));
            }).thenAssertResults();
            lines = ToolAuditTest.auditLines(capture);
        }

        assertTrue(keycloak.realm("acme").users().searchByUsername(username, true).isEmpty());
        assertEquals(1, lines.size(), lines.toString());
        assertTrue(lines.getFirst().contains("tool=\"createUser\" realm=\"acme\""), lines.toString());
        assertTrue(lines.getFirst().contains("outcome=\"limited\""), lines.toString());
        String metrics = MetricsEndpointTest.get("http://localhost:9001/q/metrics").body();
        assertTrue(metrics.contains("keycloak_mcp_tool_calls_total{outcome=\"limited\",tool=\"createUser\"}"),
                metrics);
    }

    @Test
    @Order(2)
    void anotherUserKeepsTheirBudget() {
        McpStreamableTestClient client = McpClients.connected(McpClients.VIEWER_USER);
        client.when().toolsCall("getRealm", Map.of("realm", "acme"), r -> assertFalse(r.isError(), text(r)))
                .thenAssertResults();
        client.when().toolsCall("getRealm", Map.of("realm", "acme"), r -> assertFalse(r.isError(), text(r)))
                .thenAssertResults();
    }
}
