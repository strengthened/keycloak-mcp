package io.github.strengthened.keycloakmcp.docs;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;

import io.github.strengthened.keycloakmcp.model.DocTopic;

/**
 * The docs a tag serves: the AsciiDoc files of its {@code docs/} tree under the guide and documentation prefixes,
 * without {@code templates/} directories at any depth. Paths are relative to {@code docs/}.
 */
public final class DocsIndex {

    private static final List<String> PREFIXES = List.of("documentation/server_admin/",
            "documentation/server_development/", "documentation/authorization_services/", "documentation/upgrading/",
            "documentation/release_notes/", "guides/");

    private final List<DocTopic> topics;

    private DocsIndex(List<DocTopic> topics) {
        this.topics = topics;
    }

    /** @param tree GitHub's answer to {@code git/trees/<tag>:docs?recursive=1} */
    public static DocsIndex of(JsonNode tree) {
        List<DocTopic> topics = new ArrayList<>();
        for (JsonNode entry : tree.path("tree")) {
            String path = entry.path("path").asText();
            if (entry.path("type").asText().equals("blob") && path.endsWith(".adoc")
                    && PREFIXES.stream().anyMatch(path::startsWith)
                    && !path.contains("/templates/")) {
                topics.add(new DocTopic(path, set(path), entry.path("size").asLong()));
            }
        }
        return new DocsIndex(List.copyOf(topics));
    }

    /**
     * {@code server_admin} for {@code documentation/server_admin/...}, {@code guides/server} for
     * {@code guides/server/...}, and {@code guides} for a file directly under {@code guides/}.
     */
    private static String set(String path) {
        String[] parts = path.split("/");
        if (parts[0].equals("guides")) {
            return parts.length > 2 ? "guides/" + parts[1] : "guides";
        }
        return parts[1];
    }

    public List<DocTopic> topics() {
        return topics;
    }

    /** The topics whose path contains every whitespace-separated word of {@code query}, ignoring case. */
    public List<DocTopic> matching(String query) {
        List<String> words = Arrays.stream(query.toLowerCase(Locale.ROOT).trim().split("\\s+"))
                .filter(word -> !word.isEmpty()).toList();
        return topics.stream()
                .filter(topic -> words.stream().allMatch(topic.path().toLowerCase(Locale.ROOT)::contains)).toList();
    }
}
