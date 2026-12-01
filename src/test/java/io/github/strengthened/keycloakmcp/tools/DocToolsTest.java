package io.github.strengthened.keycloakmcp.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.McpClients;
import io.github.strengthened.keycloakmcp.docs.DocsService;
import io.github.strengthened.keycloakmcp.docs.FakeGitHub;
import io.github.strengthened.keycloakmcp.docs.InjectFakeGitHub;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/** The doc tools against {@link FakeGitHub}, whose 26.8.2 tree is trimmed to a few included and excluded paths. */
@QuarkusTest
class DocToolsTest {

    static final String FLOWS = "documentation/server_admin/topics/authentication/flows.adoc";

    @InjectFakeGitHub
    FakeGitHub github;
    @Inject
    DocsService docs;

    @BeforeEach
    void forgetEarlierFetches() {
        docs.clearCaches();
        github.reset();
    }

    static String text(ToolResponse response) {
        return response.content().stream().map(c -> c.asText().text()).collect(Collectors.joining("\n"));
    }

    static JsonNode json(ToolResponse response) {
        assertFalse(response.isError(), text(response));
        try {
            return new ObjectMapper().readTree(text(response));
        } catch (JsonProcessingException e) {
            throw new AssertionError(text(response), e);
        }
    }

    static List<String> paths(JsonNode result) {
        return StreamSupport.stream(result.get("topics").spliterator(), false).map(t -> t.get("path").asText())
                .toList();
    }

    long treeRequests() {
        return github.requests().stream().filter(path -> path.startsWith("/api/git/trees/")).count();
    }

    @Test
    void listDocsServesTheIndexOfTheConnectedRelease() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listDocs", Map.of(), response -> {
                    JsonNode result = json(response);
                    assertEquals("26.8.2", result.get("version").asText());
                    assertEquals("26.8.2", result.get("docsTag").asText());
                    assertTrue(result.get("exactMatch").asBoolean(), result.toString());
                    List<String> paths = paths(result);
                    assertEquals(11, paths.size(), paths.toString());
                    assertTrue(paths.stream().noneMatch(path -> path.contains("templates/")
                            || path.startsWith("documentation/internal_resources/") || !path.endsWith(".adoc")),
                            paths.toString());
                    JsonNode flows = result.get("topics").get(2);
                    assertEquals(FLOWS, flows.get("path").asText());
                    assertEquals("server_admin", flows.get("set").asText());
                    assertEquals(9800, flows.get("size").asLong());
                })
                .thenAssertResults();

        assertEquals(List.of("/api/git/matching-refs/tags/26.8.", "/api/git/trees/26.8.2:docs?recursive=1"),
                github.requests());
        client.disconnect();
    }

    @Test
    void listDocsQueryKeepsPathsWithEveryWord() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listDocs", Map.of("query", "authentication flows"),
                        response -> assertEquals(List.of(FLOWS), paths(json(response))))
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void listDocsAtAnotherVersionNamesTheTagUsed() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listDocs", Map.of("version", "26.2.12"), response -> {
                    JsonNode result = json(response);
                    assertEquals("26.2.12", result.get("version").asText());
                    assertEquals("26.2.16", result.get("docsTag").asText());
                    assertFalse(result.get("exactMatch").asBoolean(), result.toString());
                    assertEquals(List.of("documentation/release_notes/topics/26_2_0.adoc", FLOWS,
                            "guides/server/hostname.adoc"), paths(result));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void twoCallsOnOneTagFetchTheTreeOnce() {
        McpStreamableTestClient client = McpClients.connected();

        client.when().toolsCall("listDocs", Map.of(), response -> json(response)).thenAssertResults();
        client.when().toolsCall("listDocs", Map.of("query", "hostname"),
                response -> assertEquals(List.of("guides/server/hostname.adoc"), paths(json(response))))
                .thenAssertResults();

        assertEquals(1, treeRequests(), github.requests().toString());
        client.disconnect();
    }

    @Test
    void anInvalidVersionFailsWithoutARequest() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listDocs", Map.of("version", "26.8.2/../../pom.xml"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("must be a Keycloak version such as 26.8.2"), text(response));
                })
                .toolsCall("listDocs", Map.of("version", "nightly"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("must be a Keycloak version such as 26.8.2"), text(response));
                })
                .thenAssertResults();

        assertEquals(List.of(), github.requests());
        client.disconnect();
    }
}
