package io.github.strengthened.keycloakmcp.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/**
 * With {@code MCP_READ_ONLY=true}, only the tools whose {@code readOnlyHint} is true show up and run, and the
 * {@code setup-client} prompt is gone. The client secret switch still decides {@code getClientSecret}.
 */
@QuarkusTest
@TestProfile(ReadOnlyProfile.class)
class ReadOnlyTest {

    @Test
    void onlyReadOnlyToolsAreListed() {
        TreeSet<String> expected = new TreeSet<>(ToolAnnotationsTest.EXPECTED.entrySet().stream()
                .filter(entry -> entry.getValue().readOnly()).map(Map.Entry::getKey).toList());
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsList(page -> {
                    TreeSet<String> names = new TreeSet<>(page.tools().stream().map(tool -> tool.name()).toList());
                    assertEquals(expected, names);
                    assertTrue(names.contains("getClientSecret"), names.toString());
                    assertFalse(names.contains("regenerateClientSecret"), names.toString());
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void writeToolsCannotBeCalled() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("createRealm").withArguments(Map.of("realm", "master", "confirm", true))
                .withErrorAssert(error -> assertTrue(error.message().contains("createRealm"), error.message()))
                .send()
                .toolsCall("regenerateClientSecret")
                .withArguments(Map.of("realm", "acme", "clientId", "reports-service", "confirm", true))
                .withErrorAssert(
                        error -> assertTrue(error.message().contains("regenerateClientSecret"), error.message()))
                .send()
                .toolsCall("deleteUser").withArguments(Map.of("realm", "acme", "userId",
                        "00000000-0000-0000-0000-000000000000", "expectedUsername", "bob", "confirm", true))
                .withErrorAssert(error -> assertTrue(error.message().contains("deleteUser"), error.message()))
                .send()
                .thenAssertResults();

        client.when()
                .toolsCall("listRealms", Map.of(),
                        response -> assertFalse(response.isError(), response.toString()))
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void setupClientPromptIsGone() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .promptsList(page -> {
                    List<String> names = page.prompts().stream().map(prompt -> prompt.name()).toList();
                    assertTrue(names.contains("audit-realm"), names.toString());
                    assertTrue(names.contains("troubleshoot-login"), names.toString());
                    assertFalse(names.contains("setup-client"), names.toString());
                })
                .promptsGet("setup-client").withArguments(Map.of("realm", "acme", "clientId", "read-only-check"))
                .withErrorAssert(error -> assertTrue(error.message().contains("setup-client"), error.message()))
                .send()
                .thenAssertResults();

        client.disconnect();
    }
}
