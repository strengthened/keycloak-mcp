package io.github.strengthened.keycloakmcp.observability;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkus.test.junit.QuarkusTest;

/** The MCP request timers take tag values from the request; the filter keeps them to registered names. */
@QuarkusTest
class McpTagFilterTest {

    @Test
    void tagsHoldOnlyRegisteredNamesAndTemplates() throws Exception {
        McpClients.connected().when()
                .resourcesRead("keycloak://realms/acme", r -> {
                })
                .resourcesRead("keycloak://realms/master", r -> {
                })
                .toolsCall("listRealms", r -> {
                })
                .thenAssertResults();
        McpClients.connected().when()
                .toolsCall("madeUpToolForTagTest").withErrorAssert(e -> {
                }).send()
                .promptsGet("madeUpPromptForTagTest").withErrorAssert(e -> {
                }).send()
                .thenAssertResults();

        String metrics = MetricsEndpointTest.get("http://localhost:9001/q/metrics").body();

        assertTrue(metrics.contains("resource_uri=\"keycloak://realms/{realm}\""), metrics);
        assertFalse(metrics.contains("keycloak://realms/acme"), metrics);
        assertFalse(metrics.contains("keycloak://realms/master"), metrics);
        assertTrue(metrics.contains("tool_name=\"listRealms\""), metrics);
        assertTrue(metrics.contains("tool_name=\"unknown\""), metrics);
        assertFalse(metrics.contains("madeUpToolForTagTest"), metrics);
        assertTrue(metrics.contains("prompt_name=\"unknown\""), metrics);
        assertFalse(metrics.contains("madeUpPromptForTagTest"), metrics);
        // Meters outside the MCP request timers keep their tags
        assertTrue(metrics.contains("uri=\"/mcp\""), metrics);
    }
}
