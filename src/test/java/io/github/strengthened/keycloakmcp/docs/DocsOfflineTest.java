package io.github.strengthened.keycloakmcp.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/** With {@code MCP_DOCS_DIR} and {@code MCP_DOCS_NETWORK=false}, the doc tools and resource read the directory only. */
@QuarkusTest
@TestProfile(DocsOfflineProfile.class)
class DocsOfflineTest {

    static final String FLOWS = "documentation/server_admin/topics/authentication/flows.adoc";
    static final String NOTES = "documentation/release_notes/topics/";

    @InjectFakeGitHub
    FakeGitHub github;
    @Inject
    DocsService docs;

    @BeforeEach
    void forgetEarlierFetches() {
        docs.clearCaches();
        github.reset();
    }

    static JsonNode json(ToolResponse response) {
        String text = response.content().stream().map(c -> c.asText().text()).collect(Collectors.joining("\n"));
        assertFalse(response.isError(), text);
        try {
            return new ObjectMapper().readTree(text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void theToolsReadTheDirectoryAndNothingReachesTheNetwork() throws Exception {
        String flows = Files.readString(Path.of("src/test/resources/fake-github/raw/26.8.4/" + FLOWS));
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listDocs", Map.of(), response -> {
                    JsonNode result = json(response);
                    assertEquals("26.8.4", result.get("docsTag").asText());
                    assertTrue(result.get("exactMatch").asBoolean(), result.toString());
                    List<String> paths = result.get("topics").findValuesAsText("path");
                    assertTrue(paths.contains(FLOWS), paths.toString());
                })
                .toolsCall("getDoc", Map.of("path", FLOWS), response -> {
                    JsonNode result = json(response);
                    assertEquals(flows, result.get("content").asText());
                    assertEquals("Authentication flows", result.get("title").asText());
                })
                .toolsCall("getReleaseNotes", Map.of("version", "26.4.6"), response -> {
                    JsonNode result = json(response);
                    assertEquals("26.4.6", result.get("docsTag").asText());
                    assertEquals(List.of(NOTES + "26_4_6.adoc", NOTES + "26_4_0.adoc"),
                            result.get("notes").findValuesAsText("path"));
                })
                .toolsCall("listDocs", Map.of("version", "26.8.9"), response -> {
                    JsonNode result = json(response);
                    assertEquals("26.8.4", result.get("docsTag").asText());
                    assertFalse(result.get("exactMatch").asBoolean(), result.toString());
                })
                .toolsCall("getServerVersion", Map.of(), response -> assertEquals(
                        "{\"version\":\"26.8.4\",\"docsTag\":\"26.8.4\",\"exactMatch\":true}", json(response).toString()))
                .resourcesRead("keycloak://docs/" + FLOWS.replace("/", "%2F"), response -> assertEquals(flows,
                        response.contents().getFirst().asText().text()))
                .thenAssertResults();

        assertEquals(List.of(), github.requests());
        client.disconnect();
    }
}
