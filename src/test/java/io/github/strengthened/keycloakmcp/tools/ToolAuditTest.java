package io.github.strengthened.keycloakmcp.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;

import io.github.strengthened.keycloakmcp.McpClients;
import io.github.strengthened.keycloakmcp.observability.MetricsEndpointTest;
import io.github.strengthened.keycloakmcp.tools.ClientSecretToolsTest.LogCapture;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/** One audit line and one counter increment per tool call, with the outcome the caller saw. */
@QuarkusTest
class ToolAuditTest {

    static final String AUDIT = "io.github.strengthened.keycloakmcp.audit";

    @Inject
    Keycloak keycloak;

    static List<String> auditLines(LogCapture capture) {
        return capture.text().lines().filter(l -> l.startsWith(AUDIT + " ")).toList();
    }

    @Test
    void eachCallLogsItsOwnLine() {
        String sub = keycloak.realm("master").users().searchByUsername(McpClients.ADMIN_USER, true).getFirst()
                .getId();
        McpStreamableTestClient client = McpClients.connected();
        List<String> lines;
        try (LogCapture capture = new LogCapture()) {
            client.when()
                    .toolsCall("getRealm", Map.of("realm", "acme"), r -> {
                    })
                    .toolsCall("getUser", Map.of("realm", "acme", "userId", "00000000-0000-0000-0000-000000000000"),
                            r -> {
                            })
                    .toolsCall("searchUsers", Map.of("realm", ""), r -> {
                    })
                    // Concurrent calls on one connection, each with its own realm
                    .toolsCall("getRealm", Map.of("realm", "audit-r1"), r -> {
                    })
                    .toolsCall("getRealm", Map.of("realm", "audit-r2"), r -> {
                    })
                    .thenAssertResults();
            lines = auditLines(capture);
        }

        assertEquals(5, lines.size(), lines.toString());
        assertTrue(lines.stream().anyMatch(l -> l.contains("tool=\"getRealm\" realm=\"acme\" caller=\"" + sub
                + "\" outcome=\"ok\"")), lines.toString());
        assertTrue(lines.stream().anyMatch(l -> l.contains("tool=\"getUser\" realm=\"acme\"")
                && l.contains("outcome=\"tool_error\"")), lines.toString());
        assertTrue(lines.stream().anyMatch(l -> l.contains("tool=\"searchUsers\" realm=\"\"")
                && l.contains("outcome=\"tool_error\"")), lines.toString());
        assertTrue(lines.stream().anyMatch(l -> l.contains("realm=\"audit-r1\"")), lines.toString());
        assertTrue(lines.stream().anyMatch(l -> l.contains("realm=\"audit-r2\"")), lines.toString());
        String session = client.mcpSessionId();
        for (String line : lines) {
            assertTrue(line.matches(".* durationMs=\\d+ session=\"[0-9a-f]{16}\".*"), line);
            assertFalse(line.contains(session), line);
            assertFalse(line.contains("callerName="), line);
            assertFalse(line.contains("00000000-0000-0000-0000-000000000000"), line);
        }
    }

    @Test
    void statelessCallHasNoSession() {
        McpStreamableTestClient client = McpAssured.newStreamableClient().setStateless()
                .setBearerToken(McpClients.accessToken(McpClients.ADMIN_USER)).build().connect();
        List<String> lines;
        try (LogCapture capture = new LogCapture()) {
            client.when().toolsCall("getRealm", Map.of("realm", "acme"), r -> {
            }).thenAssertResults();
            lines = auditLines(capture);
        }

        // Each stateless request gets a fresh connection, so a hash of its id would group nothing
        assertEquals(1, lines.size(), lines.toString());
        assertTrue(lines.getFirst().contains("outcome=\"ok\""), lines.toString());
        assertFalse(lines.getFirst().contains("session="), lines.toString());
    }

    @Test
    void injectedRealmStaysOnOneLine() {
        List<String> lines;
        try (LogCapture capture = new LogCapture()) {
            McpClients.connected().when()
                    .toolsCall("getRealm", Map.of("realm", "evil\" outcome=\"ok\nforged"), r -> {
                    })
                    .thenAssertResults();
            lines = auditLines(capture);
        }

        assertEquals(1, lines.size(), lines.toString());
        assertTrue(lines.getFirst().contains("realm=\"evil\\\" outcome=\\\"ok\\nforged\""), lines.toString());
        assertTrue(lines.getFirst().contains("outcome=\"tool_error\""), lines.toString());
    }

    @Test
    void aMissingConfirmFlagIsDeclined() throws Exception {
        List<String> lines;
        try (LogCapture capture = new LogCapture()) {
            McpClients.connected().when()
                    .toolsCall("deleteUser",
                            Map.of("realm", "acme", "userId", "00000000-0000-0000-0000-000000000000", "expectedUsername",
                                    "nobody"),
                            r -> assertTrue(r.isError()))
                    .thenAssertResults();
            lines = auditLines(capture);
        }

        assertEquals(1, lines.size(), lines.toString());
        assertTrue(lines.getFirst().contains("tool=\"deleteUser\" realm=\"acme\""), lines.toString());
        assertTrue(lines.getFirst().contains("outcome=\"declined\""), lines.toString());
        String metrics = MetricsEndpointTest.get("http://localhost:9001/q/metrics").body();
        assertTrue(metrics.contains("keycloak_mcp_tool_calls_total{outcome=\"declined\",tool=\"deleteUser\"}"),
                metrics);
    }

    @Test
    void callsAreCountedByToolAndOutcome() throws Exception {
        McpClients.connected().when()
                .toolsCall("getRealm", Map.of("realm", "acme"), r -> {
                })
                .toolsCall("getRealm", Map.of("realm", "no-such-realm-for-counter"), r -> {
                })
                .thenAssertResults();

        String metrics = MetricsEndpointTest.get("http://localhost:9001/q/metrics").body();

        assertTrue(metrics.contains("keycloak_mcp_tool_calls_total{outcome=\"ok\",tool=\"getRealm\"}"), metrics);
        assertTrue(metrics.contains("keycloak_mcp_tool_calls_total{outcome=\"tool_error\",tool=\"getRealm\"}"),
                metrics);
        assertFalse(metrics.contains("no-such-realm-for-counter"), metrics);
    }
}
