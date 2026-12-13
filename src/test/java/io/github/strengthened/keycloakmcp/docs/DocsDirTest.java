package io.github.strengthened.keycloakmcp.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.strengthened.keycloakmcp.docs.DocsIndex.Entry;
import io.quarkiverse.mcp.server.ToolCallException;

/**
 * A docs directory serves {@code
 *
<dir>
 * /<tag>/docs/...} and nothing outside a tag's folder.
 */
class DocsDirTest {

    @TempDir
    Path root;
    DocsDir dir;

    @BeforeEach
    void layout() throws IOException {
        write("26.8.2/docs/guides/server/hostname.adoc", "= Hostname\n");
        write("26.8.2/docs/documentation/release_notes/topics/26_8_0.adoc", "= Notes\n");
        write("26.4.6/docs/guides/a.adoc", "= A\n");
        write("latest/docs/guides/a.adoc", "= A\n");
        write("26.8/docs/guides/a.adoc", "= A\n");
        Files.createDirectories(root.resolve("26.2.1"));
        write("secret.txt", "outside\n");
        write("26.4.6/outside.txt", "next to docs, not in it\n");
        dir = new DocsDir(root);
    }

    private void write(String path, String content) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    @Test
    void onlyReleaseNamedFoldersWithDocsAreTags() {
        assertEquals(Set.of("26.4.6", "26.8.2"), dir.tags());
        assertTrue(dir.has("26.8.2"));
        assertTrue(!dir.has("26.8") && !dir.has("latest") && !dir.has("26.2.1"));
    }

    @Test
    void entriesAreTheRegularFilesOfTheTagWithTheirSizes() throws IOException {
        Files.createSymbolicLink(root.resolve("26.8.2/docs/guides/link.adoc"), root.resolve("secret.txt"));

        List<Entry> entries = dir.entries("26.8.2");

        assertEquals(Set.of(new Entry("guides/server/hostname.adoc", 11),
                new Entry("documentation/release_notes/topics/26_8_0.adoc", 8)), Set.copyOf(entries));
    }

    @Test
    void readsAFileOfTheTag() {
        assertEquals("= Hostname\n",
                new String(dir.read("26.8.2", "guides/server/hostname.adoc"), StandardCharsets.UTF_8));
    }

    @Test
    void refusesWhatLeavesTheTagFolder() throws IOException {
        Files.createSymbolicLink(root.resolve("26.8.2/docs/out.adoc"), root.resolve("secret.txt"));
        Files.createSymbolicLink(root.resolve("26.8.2/docs/outdir"), root);

        for (String path : List.of("../../secret.txt", "../../../secret.txt", root.resolve("secret.txt").toString(),
                "out.adoc", "outdir/secret.txt", "guides/../../outside.txt")) {
            ToolCallException e = assertThrows(ToolCallException.class, () -> dir.read("26.8.2", path), path);

            assertTrue(e.getMessage().startsWith("Keycloak docs unavailable: " + root), e.getMessage());
        }
    }

    @Test
    void aMissingFileOrTagIsAToolError() {
        assertThrows(ToolCallException.class, () -> dir.read("26.8.2", "guides/nope.adoc"));
        assertThrows(ToolCallException.class, () -> dir.read("26.9.9", "guides/a.adoc"));
    }

    @Test
    void aFileAboveTheCapIsRefused() throws IOException {
        Files.write(root.resolve("26.8.2/docs/guides/big.adoc"), new byte[1024 * 1024 + 1]);

        assertThrows(ToolCallException.class, () -> dir.read("26.8.2", "guides/big.adoc"));
    }

    @Test
    void aDirectoryThatIsNotReadableStopsStartup() throws IOException {
        for (Path bad : List.of(root.resolve("missing"), root.resolve("secret.txt"))) {
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> new DocsDir(bad));

            assertTrue(e.getMessage().contains("MCP_DOCS_DIR"), e.getMessage());
        }
    }
}
