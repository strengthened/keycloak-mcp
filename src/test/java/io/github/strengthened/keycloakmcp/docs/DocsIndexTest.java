package io.github.strengthened.keycloakmcp.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.model.DocTopic;

/** The index of a tag: which tree entries become topics, their sets, and the path filter. */
class DocsIndexTest {

    static DocsIndex index(String tag) throws IOException {
        try (InputStream in = DocsIndexTest.class.getResourceAsStream("/fake-github/trees/" + tag + ".json")) {
            return DocsIndex.of(new ObjectMapper().readTree(in));
        }
    }

    @Test
    void keepsTheAsciiDocUnderTheDocPrefixesWithoutTemplates() throws IOException {
        assertEquals(List.of(
                new DocTopic("documentation/release_notes/topics/26_8_0.adoc", "release_notes", 4100),
                new DocTopic("documentation/server_admin/topics/authentication.adoc", "server_admin", 640),
                new DocTopic("documentation/server_admin/topics/authentication/flows.adoc", "server_admin", 9800),
                new DocTopic("documentation/server_admin/topics/authentication/password-policies.adoc",
                        "server_admin", 7300),
                new DocTopic("documentation/authorization_services/topics/overview.adoc", "authorization_services",
                        1500),
                new DocTopic("documentation/server_development/topics/auth-spi.adoc", "server_development", 92022),
                new DocTopic("documentation/upgrading/topics/changes/changes-26_8_0.adoc", "upgrading", 3300),
                new DocTopic("guides/attributes.adoc", "guides", 1800),
                new DocTopic("guides/securing-apps/oidc-layers.adoc", "guides/securing-apps", 5400),
                new DocTopic("guides/server/hostname.adoc", "guides/server", 12000),
                new DocTopic("guides/upgrading/flows-migration.adoc", "guides/upgrading", 1900)),
                index("26.8.2").topics());
    }

    @Test
    void aDirectoryGivesTheIndexOfTheSameTree(@TempDir Path dir) throws IOException {
        JsonNode tree;
        try (InputStream in = DocsIndexTest.class.getResourceAsStream("/fake-github/trees/26.8.2.json")) {
            tree = new ObjectMapper().readTree(in);
        }
        for (JsonNode entry : tree.path("tree")) {
            if (entry.path("type").asText().equals("blob")) {
                Path file = dir.resolve("26.8.2/docs").resolve(entry.path("path").asText());
                Files.createDirectories(file.getParent());
                Files.write(file, new byte[entry.path("size").asInt()]);
            }
        }

        List<DocsIndex.Entry> entries = new DocsDir(dir).entries("26.8.2");

        assertEquals(sorted(DocsIndex.of(tree).topics()), sorted(DocsIndex.of(entries).topics()));
    }

    private static List<DocTopic> sorted(List<DocTopic> topics) {
        return topics.stream().sorted(Comparator.comparing(DocTopic::path)).toList();
    }

    @Test
    void queryKeepsPathsWithEveryWordIgnoringCase() throws IOException {
        DocsIndex index = index("26.8.2");

        assertEquals(List.of("documentation/server_admin/topics/authentication/flows.adoc"),
                index.matching("  Authentication   FLOWS ").stream().map(DocTopic::path).toList());
        assertEquals(List.of("documentation/server_admin/topics/authentication/flows.adoc",
                "guides/upgrading/flows-migration.adoc"),
                index.matching("flows").stream().map(DocTopic::path).toList());
    }

    @Test
    void titleComesFromTheGuideHeaderBeforeAnyHeading() {
        assertEquals("Configuring the hostname (v2)", DocsIndex.title("guides/server/hostname.adoc",
                "<#import \"/templates/guide.adoc\" as tmpl>\n\n<@tmpl.guide\ntitle=\"Configuring the hostname (v2)\"\n"
                        + "summary=\"S\">\n\n== Why the hostname matters\n"));
    }

    @Test
    void titleComesFromTheFirstHeadingWithoutItsEqualSigns() {
        assertEquals("Authentication flows", DocsIndex.title("documentation/server_admin/topics/authentication/flows.adoc",
                "[[_authentication-flows]]\n\n====\nnot a heading\n====\n\n=== Authentication flows\n\n==== Built-in flows\n"));
    }

    @Test
    void titleDropsTrailingWhitespace() {
        assertEquals("Realm keys", DocsIndex.title("documentation/server_admin/topics/realms/keys.adoc",
                "==  Realm keys \t\r\n\nText.\n"));
    }

    @Test
    void titleFallsBackToTheFileName() {
        assertEquals("password-policies.adoc", DocsIndex.title(
                "documentation/server_admin/topics/authentication/password-policies.adoc", "Text without a heading.\n"));
    }

    @Test
    void includesResolveRelativeToTheFileAndKeepOnlyIndexPaths() throws IOException {
        String content = """
                include::password-policies.adoc[]
                include::conditions.adoc[leveloffset=+1]
                include::{project_templates}/attributes.adoc[]
                include::../../../upgrading/topics/changes/changes-26_8_0.adoc[]
                include::../../../../../../pom.xml[]
                include::password-policies.adoc[]
                 include::indented.adoc[]
                """;

        assertEquals(List.of("documentation/server_admin/topics/authentication/password-policies.adoc",
                "documentation/upgrading/topics/changes/changes-26_8_0.adoc"),
                index("26.8.2").includes("documentation/server_admin/topics/authentication/flows.adoc", content));
    }

    @Test
    void containsOnlyIndexPaths() throws IOException {
        DocsIndex index = index("26.8.2");

        assertEquals(true, index.contains("guides/server/hostname.adoc"));
        assertEquals(false, index.contains("guides/templates/guide.adoc"));
        assertEquals(false, index.contains("guides/server/pom.xml"));
    }

    @Test
    void blankQueryKeepsEveryTopic() throws IOException {
        DocsIndex index = index("26.8.2");

        assertEquals(index.topics(), index.matching(" "));
    }
}
