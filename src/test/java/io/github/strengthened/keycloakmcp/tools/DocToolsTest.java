package io.github.strengthened.keycloakmcp.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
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

    static String fixture(String path) {
        try (InputStream in = DocToolsTest.class.getResourceAsStream("/fake-github/raw/26.8.2/" + path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    long fileRequests() {
        return github.requests().stream().filter(path -> path.startsWith("/raw/")).count();
    }

    @Test
    void getDocReturnsTheTopicOfTheConnectedRelease() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getDoc", Map.of("path", FLOWS), response -> {
                    JsonNode result = json(response);
                    assertEquals("26.8.2", result.get("version").asText());
                    assertEquals("26.8.2", result.get("docsTag").asText());
                    assertTrue(result.get("exactMatch").asBoolean(), result.toString());
                    assertEquals(FLOWS, result.get("path").asText());
                    assertEquals("Authentication flows", result.get("title").asText());
                    assertEquals("https://github.com/keycloak/keycloak/blob/26.8.2/docs/" + FLOWS,
                            result.get("sourceUrl").asText());
                    assertEquals(List.of("documentation/server_admin/topics/authentication/password-policies.adoc",
                            "documentation/upgrading/topics/changes/changes-26_8_0.adoc"),
                            StreamSupport.stream(result.get("includes").spliterator(), false).map(JsonNode::asText)
                                    .toList());
                    assertEquals(fixture(FLOWS), result.get("content").asText());
                    assertTrue(result.get("nextOffset").isNull(), result.toString());
                })
                .toolsCall("getDoc", Map.of("path", "guides/server/hostname.adoc"),
                        response -> assertEquals("Configuring the hostname (v2)", json(response).get("title").asText()))
                .toolsCall("getDoc", Map.of("path", "documentation/server_admin/topics/authentication/password-policies.adoc"),
                        response -> assertEquals("password-policies.adoc", json(response).get("title").asText()))
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void getDocPagesALongTopic() {
        String path = "documentation/server_development/topics/auth-spi.adoc";
        String whole = fixture(path);
        StringBuilder read = new StringBuilder();
        McpStreamableTestClient client = McpClients.connected();

        client.when().toolsCall("getDoc", Map.of("path", path), response -> {
            JsonNode result = json(response);
            assertEquals(40_000, result.get("content").asText().length());
            assertEquals(40_000, result.get("nextOffset").asInt());
            assertEquals("Authentication SPI", result.get("title").asText());
            read.append(result.get("content").asText());
        }).thenAssertResults();
        client.when().toolsCall("getDoc", Map.of("path", path, "offset", 40_000), response -> {
            JsonNode result = json(response);
            assertEquals(80_000, result.get("nextOffset").asInt());
            read.append(result.get("content").asText());
        }).thenAssertResults();
        client.when().toolsCall("getDoc", Map.of("path", path, "offset", 80_000), response -> {
            JsonNode result = json(response);
            assertTrue(result.get("nextOffset").isNull(), result.toString());
            read.append(result.get("content").asText());
        }).thenAssertResults();
        client.when().toolsCall("getDoc", Map.of("path", path, "offset", 100_000), response -> {
            JsonNode result = json(response);
            assertEquals("", result.get("content").asText());
            assertTrue(result.get("nextOffset").isNull(), result.toString());
        }).thenAssertResults();

        assertEquals(whole, read.toString());
        assertEquals(1, fileRequests(), github.requests().toString());
        client.disconnect();
    }

    @Test
    void getDocRefusesPathsOutsideTheIndexWithoutAFileRequest() {
        McpStreamableTestClient client = McpClients.connected();
        Map<String, String> refused = new LinkedHashMap<>();
        for (String path : List.of("documentation/internal_resources/styleguide.adoc", "guides/templates/guide.adoc",
                "../pom.xml", "/guides/server/hostname.adoc", "guides/server/hostname.adoc?x=1",
                "guides/server/hostname.adoc#top", "guides%2Fserver%2Fhostname.adoc", "guides/server/pom.xml")) {
            client.when().toolsCall("getDoc", Map.of("path", path), response -> {
                assertTrue(response.isError(), text(response));
                refused.put(path, text(response));
            }).thenAssertResults();
        }

        refused.forEach((path, message) -> assertEquals(
                "No doc " + path + " in Keycloak 26.8.2; use listDocs to find one", message));
        assertEquals(0, fileRequests(), github.requests().toString());
        client.disconnect();
    }

    @Test
    void twoGetDocCallsOnOnePathFetchItOnceAndShareTheTreeWithListDocs() {
        McpStreamableTestClient client = McpClients.connected();

        client.when().toolsCall("listDocs", Map.of(), response -> json(response)).thenAssertResults();
        client.when().toolsCall("getDoc", Map.of("path", FLOWS), response -> json(response)).thenAssertResults();
        client.when().toolsCall("getDoc", Map.of("path", FLOWS), response -> json(response)).thenAssertResults();

        assertEquals(1, treeRequests(), github.requests().toString());
        assertEquals(1, fileRequests(), github.requests().toString());
        client.disconnect();
    }

    @Test
    void getDocAtAnotherVersionChecksThatTagsIndex() {
        McpStreamableTestClient client = McpClients.connected();

        client.when().toolsCall("getDoc", Map.of("path", "guides/upgrading/flows-migration.adoc", "version", "26.2.12"),
                response -> {
                    assertTrue(response.isError(), text(response));
                    assertEquals("No doc guides/upgrading/flows-migration.adoc in Keycloak 26.2.16; use listDocs to find one",
                            text(response));
                })
                .toolsCall("getDoc", Map.of("path", FLOWS, "offset", -1), response -> assertTrue(response.isError()))
                .thenAssertResults();

        client.disconnect();
    }

    static final String NOTES = "documentation/release_notes/topics/";

    static List<String> notePaths(JsonNode result) {
        return StreamSupport.stream(result.get("notes").spliterator(), false).map(n -> n.get("path").asText()).toList();
    }

    @Test
    void getReleaseNotesListsTheMinorsNotesUpToTheVersionNewestFirst() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getReleaseNotes", Map.of("version", "26.4.6"), response -> {
                    JsonNode result = json(response);
                    assertEquals("26.4.6", result.get("docsTag").asText());
                    assertTrue(result.get("exactMatch").asBoolean(), result.toString());
                    assertEquals(List.of(NOTES + "26_4_6.adoc", NOTES + "26_4_0.adoc"), notePaths(result));
                    assertEquals("= Keycloak 26.4.6\n\nFixture text: what changed in 26.4.6.\n",
                            result.get("notes").get(0).get("content").asText());
                    assertEquals("= Keycloak 26.4.0\n\nFixture text: what changed in 26.4.0.\n",
                            result.get("notes").get(1).get("content").asText());
                })
                .toolsCall("getReleaseNotes", Map.of("version", "26.4.3"), response -> {
                    JsonNode result = json(response);
                    assertEquals("26.4.3", result.get("version").asText());
                    assertEquals("26.4.6", result.get("docsTag").asText());
                    assertFalse(result.get("exactMatch").asBoolean(), result.toString());
                    assertEquals(List.of(NOTES + "26_4_0.adoc"), notePaths(result));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void getReleaseNotesDefaultsToTheConnectedRelease() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getReleaseNotes", Map.of(), response -> {
                    JsonNode result = json(response);
                    assertEquals("26.8.2", result.get("version").asText());
                    assertEquals("26.8.2", result.get("docsTag").asText());
                    assertEquals(List.of(NOTES + "26_8_0.adoc"), notePaths(result));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void getReleaseNotesOfAMinorWithoutNotesIsEmpty() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getReleaseNotes", Map.of("version", "26.6.1"), response -> {
                    JsonNode result = json(response);
                    assertEquals("26.6.1", result.get("docsTag").asText());
                    assertEquals(List.of(), notePaths(result));
                })
                .thenAssertResults();

        assertEquals(0, fileRequests(), github.requests().toString());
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
                .toolsCall("getReleaseNotes", Map.of("version", "26.8.2?x"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("must be a Keycloak version such as 26.8.2"), text(response));
                })
                .thenAssertResults();

        assertEquals(List.of(), github.requests());
        client.disconnect();
    }
}
