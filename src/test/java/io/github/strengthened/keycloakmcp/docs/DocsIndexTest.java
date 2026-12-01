package io.github.strengthened.keycloakmcp.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import org.junit.jupiter.api.Test;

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
                new DocTopic("documentation/server_development/topics/auth-spi.adoc", "server_development", 22000),
                new DocTopic("documentation/upgrading/topics/changes/changes-26_8_0.adoc", "upgrading", 3300),
                new DocTopic("guides/attributes.adoc", "guides", 1800),
                new DocTopic("guides/securing-apps/oidc-layers.adoc", "guides/securing-apps", 5400),
                new DocTopic("guides/server/hostname.adoc", "guides/server", 12000),
                new DocTopic("guides/upgrading/flows-migration.adoc", "guides/upgrading", 1900)),
                index("26.8.2").topics());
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
    void blankQueryKeepsEveryTopic() throws IOException {
        DocsIndex index = index("26.8.2");

        assertEquals(index.topics(), index.matching(" "));
    }
}
