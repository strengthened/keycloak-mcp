package io.github.strengthened.keycloakmcp.docs;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/** Serves the docs from a directory built from the raw fixtures, with {@code MCP_DOCS_NETWORK=false}. */
public class DocsOfflineProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        try {
            Path dir = Files.createTempDirectory(Files.createDirectories(Path.of("target")), "docs-offline");
            OfflineDocs.build(dir, "26.4.6", "26.8.2", "26.8.3", "26.8.4");
            return Map.of("MCP_DOCS_DIR", dir.toAbsolutePath().toString(), "MCP_DOCS_NETWORK", "false");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
