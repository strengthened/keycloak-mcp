package io.github.strengthened.keycloakmcp.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/** With {@code MCP_DOCS_ENABLED=false}, no docs surface shows up or runs, and nothing reaches GitHub. */
@QuarkusTest
@TestProfile(DocsDisabledProfile.class)
class DocsDisabledTest {

    static final List<String> DOC_TOOLS = List.of("listDocs", "getDoc", "getReleaseNotes");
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

    @Test
    void docSurfacesAreNotListed() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsList(page -> {
                    List<String> names = page.tools().stream().map(tool -> tool.name()).toList();
                    assertTrue(names.contains("getServerVersion"), names.toString());
                    DOC_TOOLS.forEach(tool -> assertFalse(names.contains(tool), names.toString()));
                })
                .resourcesTemplatesList(page -> {
                    List<String> templates = page.templates().stream().map(t -> t.uriTemplate()).toList();
                    assertTrue(templates.contains("keycloak://realms/{realm}"), templates.toString());
                    assertFalse(templates.contains("keycloak://docs/{path}"), templates.toString());
                })
                .resourcesList(page -> assertTrue(
                        page.resources().stream().anyMatch(r -> r.uri().equals("keycloak://server/version")),
                        page.resources().toString()))
                .promptsList(page -> {
                    List<String> names = page.prompts().stream().map(prompt -> prompt.name()).toList();
                    assertTrue(names.contains("audit-realm"), names.toString());
                    assertFalse(names.contains("review-upgrade"), names.toString());
                })
                .thenAssertResults();

        assertEquals(List.of(), github.requests());
        client.disconnect();
    }

    @Test
    void docSurfacesCannotBeCalled() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listDocs").withArguments(Map.of())
                .withErrorAssert(error -> assertTrue(error.message().contains("listDocs"), error.message()))
                .send()
                .toolsCall("getDoc").withArguments(Map.of("path", FLOWS))
                .withErrorAssert(error -> assertTrue(error.message().contains("getDoc"), error.message()))
                .send()
                .toolsCall("getReleaseNotes").withArguments(Map.of())
                .withErrorAssert(error -> assertTrue(error.message().contains("getReleaseNotes"), error.message()))
                .send()
                .resourcesRead("keycloak://docs/" + FLOWS.replace("/", "%2F"))
                .withErrorAssert(error -> assertTrue(error.message().contains("keycloak://docs/"), error.message()))
                .send()
                .promptsGet("review-upgrade").withArguments(Map.of("targetVersion", "26.9.0"))
                .withErrorAssert(error -> assertTrue(error.message().contains("review-upgrade"), error.message()))
                .send()
                .thenAssertResults();

        assertEquals(List.of(), github.requests());
        client.disconnect();
    }

    @Test
    void serverVersionHasNoDocsTag() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getServerVersion", Map.of(), response -> {
                    String text = response.content().stream().map(c -> c.asText().text())
                            .collect(Collectors.joining());
                    assertEquals("{\"version\":\"26.8.2\",\"docsTag\":null,\"exactMatch\":null}", text);
                })
                .resourcesRead("keycloak://server/version", response -> assertEquals(
                        "{\"version\":\"26.8.2\",\"docsTag\":null,\"exactMatch\":null}",
                        response.contents().getFirst().asText().text()))
                .thenAssertResults();

        assertEquals(List.of(), github.requests());
        client.disconnect();
    }

    @Test
    void docsServiceRefusesEveryCallWithoutARequest() {
        for (Runnable call : List.<Runnable> of(() -> docs.listDocs(null, null), () -> docs.doc(FLOWS, null, 0),
                () -> docs.releaseNotes(null), () -> docs.topic(FLOWS))) {
            ToolCallException error = assertThrows(ToolCallException.class, call::run);
            assertEquals("Keycloak docs are off (MCP_DOCS_ENABLED=false)", error.getMessage());
        }

        assertEquals(List.of(), github.requests());
    }
}
