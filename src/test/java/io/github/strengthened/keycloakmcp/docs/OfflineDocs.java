package io.github.strengthened.keycloakmcp.docs;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/** A docs directory built from the {@link FakeGitHub} raw fixtures: {@code <root>/<tag>/docs/...}. */
final class OfflineDocs {

    private static final Path RAW = Path.of("src", "test", "resources", "fake-github", "raw");

    private OfflineDocs() {
    }

    static Path build(Path root, String... tags) {
        for (String tag : tags) {
            Path docs = root.resolve(tag).resolve("docs");
            try (Stream<Path> files = Files.walk(RAW.resolve(tag))) {
                for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
                    Path target = docs.resolve(RAW.resolve(tag).relativize(file).toString());
                    Files.createDirectories(target.getParent());
                    Files.copy(file, target);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return root;
    }

    /** Empty tag folders, {@code <root>/<tag>/docs}, for tests that only resolve tags. */
    static Path empty(Path root, String... tags) {
        for (String tag : tags) {
            try {
                Files.createDirectories(root.resolve(tag).resolve("docs"));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return root;
    }
}
