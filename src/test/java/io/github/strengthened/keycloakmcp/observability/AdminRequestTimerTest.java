package io.github.strengthened.keycloakmcp.observability;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkus.test.junit.QuarkusTest;

/** Admin API calls are timed by method, route template and status; the route never holds a realm name or an id. */
@QuarkusTest
class AdminRequestTimerTest {

    static final String ROUTE = "route=\"/admin/realms/{realm}/users/{id}\"";

    @Inject
    Keycloak keycloak;

    @Test
    void adminRequestsAreTimedByRouteTemplate() throws Exception {
        String userId = keycloak.realm("acme").users().searchByUsername("jdoe", true).getFirst().getId();
        McpClients.connected().when()
                .toolsCall("getUser", Map.of("realm", "acme", "userId", userId), r -> {
                })
                .toolsCall("getUser", Map.of("realm", "acme", "userId", "00000000-0000-0000-0000-000000000000"), r -> {
                })
                .thenAssertResults();

        String metrics = MetricsEndpointTest.get("http://localhost:9001/q/metrics").body();
        String timer = metrics.lines().filter(l -> l.startsWith("keycloak_mcp_admin_requests_seconds"))
                .reduce("", (a, b) -> a + b + "\n");

        assertTrue(timer.contains("keycloak_mcp_admin_requests_seconds_count{method=\"GET\"," + ROUTE
                + ",status=\"200\"}"), metrics);
        assertTrue(timer.contains("keycloak_mcp_admin_requests_seconds_count{method=\"GET\"," + ROUTE
                + ",status=\"404\"}"), metrics);
        // The configured admin client (the one stdio uses, injected here) is timed too
        assertTrue(timer.contains("route=\"/admin/realms/{realm}/users\",status=\"200\""), timer);
        assertFalse(timer.contains("acme"), timer);
        assertFalse(timer.contains(userId), timer);
        // The token endpoint is not an Admin API route
        assertFalse(timer.contains("openid-connect"), timer);
    }
}
