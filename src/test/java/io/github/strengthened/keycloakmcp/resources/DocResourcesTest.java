package io.github.strengthened.keycloakmcp.resources;

import static io.github.strengthened.keycloakmcp.resources.RealmResourcesTest.readTree;
import static io.github.strengthened.keycloakmcp.resources.RealmResourcesTest.single;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.IntStream;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.github.strengthened.keycloakmcp.McpClients;
import io.github.strengthened.keycloakmcp.docs.DocsService;
import io.github.strengthened.keycloakmcp.docs.FakeGitHub;
import io.github.strengthened.keycloakmcp.docs.InjectFakeGitHub;
import io.quarkiverse.mcp.server.CompletionResponse;
import io.quarkiverse.mcp.server.JsonRpcErrorCodes;
import io.quarkiverse.mcp.server.TextResourceContents;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/** The version resource and the docs template against {@link FakeGitHub}. */
@QuarkusTest
class DocResourcesTest {

    static final String TEMPLATE = "keycloak://docs/{path}";
    static final String FLOWS = "documentation%2Fserver_admin%2Ftopics%2Fauthentication%2Fflows.adoc";

    @InjectFakeGitHub
    FakeGitHub github;
    @Inject
    DocsService docs;

    @BeforeEach
    void forgetEarlierFetches() {
        docs.clearCaches();
        github.reset();
    }

    long fileRequests() {
        return github.requests().stream().filter(path -> path.startsWith("/raw/")).count();
    }

    @Test
    void versionResourceReadsAsJson() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .resourcesList(page -> {
                    var version = page.resources().stream().filter(r -> r.uri().equals("keycloak://server/version"))
                            .toList();
                    assertEquals(1, version.size(), page.resources().toString());
                    assertEquals("application/json", version.getFirst().mimeType());
                })
                .resourcesRead("keycloak://server/version", response -> {
                    TextResourceContents contents = single(response);
                    assertEquals("application/json", contents.mimeType());
                    assertEquals("{\"version\":\"26.8.2\",\"docsTag\":\"26.8.2\",\"exactMatch\":true}",
                            readTree(contents.text()).toString());
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void docsTemplateReturnsTheWholeTopicAsAsciiDoc() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .resourcesTemplatesList(page -> {
                    var templates = page.templates().stream().filter(t -> t.uriTemplate().equals(TEMPLATE)).toList();
                    assertEquals(1, templates.size(), page.templates().toString());
                    assertEquals("text/asciidoc", templates.getFirst().mimeType());
                })
                .resourcesRead("keycloak://docs/" + FLOWS, response -> {
                    TextResourceContents contents = single(response);
                    assertEquals("keycloak://docs/" + FLOWS, contents.uri());
                    assertEquals("text/asciidoc", contents.mimeType());
                    assertTrue(contents.text().startsWith("[[_authentication-flows]]\n\n=== Authentication flows"),
                            contents.text());
                })
                .thenAssertResults();

        assertEquals(List.of("/raw/26.8.2/docs/documentation/server_admin/topics/authentication/flows.adoc"),
                github.requests().stream().filter(path -> path.startsWith("/raw/")).toList());
        client.disconnect();
    }

    @Test
    void docsTemplateCompletesEncodedIndexPaths() {
        McpStreamableTestClient client = McpClients.connected();
        List<String> expected = List.of("documentation%2Fserver_admin%2Ftopics%2Fauthentication.adoc", FLOWS,
                "documentation%2Fserver_admin%2Ftopics%2Fauthentication%2Fpassword-policies.adoc");

        client.when()
                .resourceTemplateComplete(TEMPLATE, "path", "documentation/server_admin/topics/auth",
                        completion -> assertEquals(expected, completion.values()))
                .resourceTemplateComplete(TEMPLATE, "path", "documentation%2Fserver_admin%2Ftopics%2Fauth",
                        completion -> assertEquals(expected, completion.values()))
                .resourceTemplateComplete(TEMPLATE, "path", "nothing/here",
                        completion -> assertEquals(List.of(), completion.values()))
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void completionMatchesAnywhereInThePathWithPrefixMatchesFirst() {
        List<String> paths = List.of("documentation/server_admin/topics/hostname-notes.adoc", "guides/server/hostname.adoc",
                "hostname/intro.adoc", "guides/server/proxy.adoc");

        assertEquals(List.of("hostname%2Fintro.adoc", "documentation%2Fserver_admin%2Ftopics%2Fhostname-notes.adoc",
                "guides%2Fserver%2Fhostname.adoc"), DocResources.complete(paths, "HostName").values());
        assertEquals(List.of("guides%2Fserver%2Fhostname.adoc"),
                DocResources.complete(paths, "server%2Fhostname").values());
    }

    @Test
    void completionStopsAtFifty() {
        List<String> paths = IntStream.range(0, 60).mapToObj(i -> "guides/server/t" + i + ".adoc").toList();

        CompletionResponse completion = DocResources.complete(paths, "guides/server/");

        assertEquals(50, completion.values().size());
        assertEquals("guides%2Fserver%2Ft0.adoc", completion.values().getFirst());
        assertEquals(60, completion.total());
        assertTrue(completion.hasMore());
    }

    @Test
    void pathsOutsideTheIndexAreNotFoundWithoutAFileRequest() {
        McpStreamableTestClient client = McpClients.connected();

        for (String path : List.of("..%2Fpom.xml",
                "documentation%252Fserver_admin%252Ftopics%252Fauthentication%252Fflows.adoc",
                "guides%2Fnope.adoc", "%E0%A4%A")) {
            client.when()
                    .resourcesRead("keycloak://docs/" + path)
                    .withErrorAssert(error -> {
                        assertEquals(JsonRpcErrorCodes.RESOURCE_NOT_FOUND, error.code(), path + ": " + error);
                        assertTrue(error.message().contains("use listDocs to find one"), path + ": " + error);
                    })
                    .send()
                    .thenAssertResults();
        }

        assertEquals(0, fileRequests(), github.requests().toString());
        client.disconnect();
    }

    @Test
    void unreachableGitHubIsAnInternalErrorNamingTheHost() {
        McpStreamableTestClient client = McpClients.connected();
        github.stop();
        try {
            client.when()
                    .resourcesRead("keycloak://docs/" + FLOWS)
                    .withErrorAssert(error -> {
                        assertEquals(JsonRpcErrorCodes.INTERNAL_ERROR, error.code(), error.toString());
                        assertTrue(error.message().startsWith("Keycloak docs unavailable: localhost"), error.toString());
                    })
                    .send()
                    .thenAssertResults();
        } finally {
            github.restart();
        }

        client.disconnect();
    }
}
