package io.github.strengthened.keycloakmcp.docs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import io.github.strengthened.keycloakmcp.docs.DocsIndex.Entry;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkus.runtime.Startup;

/**
 * The docs a directory holds: {@code
 *
<dir>
 * /<tag>/docs/...} for each release tag, the same layout as GitHub's
 * {@code docs/} tree. Tags are read once, at startup, so a new folder needs a restart. A read never leaves a tag's
 * {@code docs/} folder, by path or by symbolic link, and a file is capped at 1 MB like a file from the network.
 * Built at startup, so an unreadable directory, or {@code MCP_DOCS_NETWORK=false} without one, stops the server.
 */
@Startup
@Singleton
public class DocsDir {

    private static final Pattern RELEASE = Pattern.compile("\\d+\\.\\d+\\.\\d+");
    private static final int CAP = 1024 * 1024;

    private final Path root;
    private final Set<String> tags;

    @Inject
    DocsDir(DocsConfig config) {
        this(config.enabled() ? root(config) : null);
    }

    /** @param root null when no directory is set */
    DocsDir(Path root) {
        this.root = root;
        this.tags = root == null ? Set.of() : readTags(root);
    }

    private static Path root(DocsConfig config) {
        if (config.dir().isEmpty()) {
            if (!config.network()) {
                throw new IllegalStateException(
                        "MCP_DOCS_NETWORK=false serves the docs from MCP_DOCS_DIR only, and MCP_DOCS_DIR is not set");
            }
            return null;
        }
        return Path.of(config.dir().get());
    }

    private static Set<String> readTags(Path root) {
        if (!Files.isDirectory(root) || !Files.isReadable(root)) {
            throw new IllegalStateException("MCP_DOCS_DIR is " + root + ", which is not a readable directory");
        }
        Set<String> tags = new TreeSet<>();
        try (Stream<Path> folders = Files.list(root)) {
            folders.filter(folder -> RELEASE.matcher(folder.getFileName().toString()).matches()
                    && Files.isDirectory(folder.resolve("docs"))).forEach(folder -> tags.add(folder.getFileName().toString()));
        } catch (IOException e) {
            throw new IllegalStateException("MCP_DOCS_DIR is " + root + ", which cannot be listed: " + e, e);
        }
        return Set.copyOf(tags);
    }

    /** The release tags with a {@code docs/} folder. */
    Set<String> tags() {
        return tags;
    }

    boolean has(String tag) {
        return tags.contains(tag);
    }

    /** The regular files under the tag's {@code docs/} folder; symbolic links are not followed or listed. */
    List<Entry> entries(String tag) {
        Path docs = docs(tag);
        List<Entry> entries = new ArrayList<>();
        try (Stream<Path> files = Files.walk(docs)) {
            for (Path file : (Iterable<Path>) files.sorted()::iterator) {
                if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    entries.add(new Entry(docs.relativize(file).toString().replace('\\', '/'), Files.size(file)));
                }
            }
        } catch (IOException e) {
            throw unavailable("cannot be read: " + e);
        }
        return entries;
    }

    /** @param path relative to {@code docs/}, as in the index */
    byte[] read(String tag, String path) {
        Path docs = docs(tag);
        Path file = docs.resolve(path).normalize();
        try {
            Path real = file.startsWith(docs) ? file.toRealPath() : null;
            if (real == null || !real.startsWith(docs.toRealPath())) {
                throw unavailable("does not serve " + path);
            }
            if (!Files.isRegularFile(real)) {
                throw unavailable("has no " + tag + "/" + path);
            }
            if (Files.size(real) > CAP) {
                throw unavailable("holds " + tag + "/" + path + ", which is above 1 MB");
            }
            return Files.readAllBytes(real);
        } catch (NoSuchFileException e) {
            throw unavailable("has no " + tag + "/" + path);
        } catch (IOException e) {
            throw unavailable("cannot read " + tag + "/" + path + ": " + e);
        }
    }

    private Path docs(String tag) {
        if (!has(tag)) {
            throw unavailable("has no docs for " + tag);
        }
        return root.resolve(tag).resolve("docs");
    }

    private ToolCallException unavailable(String reason) {
        return new ToolCallException("Keycloak docs unavailable: " + root + " " + reason);
    }
}
