package io.github.strengthened.keycloakmcp.observability;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;

import io.github.strengthened.keycloakmcp.McpClients;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/** MCP_TRACING_KEEP_PATH_IDS=true keeps the real Admin API path; the query string still goes. */
@QuarkusTest
@TestProfile(TracingProfile.KeepPathIds.class)
class TracingKeepPathIdsTest {

    static final AttributeKey<String> URL_FULL = AttributeKey.stringKey("url.full");

    @Inject
    InMemorySpanExporter spans;
    @Inject
    Keycloak keycloak;

    @Test
    void realPathsAreKept() throws Exception {
        String userId = keycloak.realm("acme").users().searchByUsername("jdoe", true).getFirst().getId();
        spans.reset();
        McpClients.connected().when()
                .toolsCall("getUser", Map.of("realm", "acme", "userId", userId), r -> {
                })
                .toolsCall("searchUsers", Map.of("realm", "acme", "search", "marker-k3p"), r -> {
                })
                .thenAssertResults();

        String suffix = "/admin/realms/acme/users/" + userId;
        for (int i = 0; i < 100 && urls().stream().noneMatch(u -> u.endsWith(suffix)); i++) {
            Thread.sleep(100);
        }

        assertTrue(urls().stream().anyMatch(u -> u.endsWith(suffix)), urls().toString());
        assertFalse(urls().stream().anyMatch(u -> u.contains("marker-k3p") || u.contains("?")), urls().toString());
    }

    List<String> urls() {
        return spans.getFinishedSpanItems().stream().map(SpanData::getAttributes).map(a -> a.get(URL_FULL))
                .filter(u -> u != null).toList();
    }
}
