package io.github.strengthened.keycloakmcp.docs;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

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

    private static final Pattern GUIDE_TITLE = Pattern.compile("<@tmpl\\.guide\\b[^>]*?\\btitle=\"([^\"]*)\"",
            Pattern.DOTALL);
    private static final Pattern HEADING = Pattern.compile("^=+[ \\t]+(\\S.*)$", Pattern.MULTILINE);
    private static final Pattern INCLUDE = Pattern.compile("^include::([^\\[\\s]+)\\[", Pattern.MULTILINE);

    private final List<DocTopic> topics;
    private final Set<String> paths;

    private DocsIndex(List<DocTopic> topics) {
        this.topics = topics;
        this.paths = topics.stream().map(DocTopic::path).collect(Collectors.toUnmodifiableSet());
    }

    /** A file of a tag's {@code docs/} tree: its path relative to {@code docs/}, with {@code /}, and its size. */
    public record Entry(String path, long size) {
    }

    /** @param tree GitHub's answer to {@code git/trees/<tag>:docs?recursive=1} */
    public static DocsIndex of(JsonNode tree) {
        List<Entry> entries = new ArrayList<>();
        for (JsonNode entry : tree.path("tree")) {
            if (entry.path("type").asText().equals("blob")) {
                entries.add(new Entry(entry.path("path").asText(), entry.path("size").asLong()));
            }
        }
        return of(entries);
    }

    /** The one filter of both sources: the tree GitHub answers with and the files of a docs directory. */
    public static DocsIndex of(List<Entry> entries) {
        List<DocTopic> topics = new ArrayList<>();
        for (Entry entry : entries) {
            String path = entry.path();
            if (path.endsWith(".adoc") && PREFIXES.stream().anyMatch(path::startsWith)
                    && !path.contains("/templates/")) {
                topics.add(new DocTopic(path, set(path), entry.size()));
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

    /**
     * The {@code title="..."} of a guide's {@code <@tmpl.guide>} header, else the first {@code =} heading without its
     * {@code =} signs, else the file name.
     */
    public static String title(String path, String content) {
        Matcher guide = GUIDE_TITLE.matcher(content);
        if (guide.find()) {
            return guide.group(1);
        }
        Matcher heading = HEADING.matcher(content);
        return heading.find() ? heading.group(1).strip() : path.substring(path.lastIndexOf('/') + 1);
    }

    /** The index paths of the file's {@code include::} lines, resolved relative to the file, in order, once each. */
    public List<String> includes(String path, String content) {
        String dir = path.substring(0, path.lastIndexOf('/') + 1);
        Set<String> includes = new LinkedHashSet<>();
        Matcher include = INCLUDE.matcher(content);
        while (include.find()) {
            String resolved = normalize(dir + include.group(1));
            if (resolved != null && contains(resolved)) {
                includes.add(resolved);
            }
        }
        return List.copyOf(includes);
    }

    /** {@code a/b/../c} → {@code a/c}; null when it climbs above {@code docs/}. */
    private static String normalize(String path) {
        Deque<String> parts = new ArrayDeque<>();
        for (String part : path.split("/")) {
            if (part.equals("..")) {
                if (parts.pollLast() == null) {
                    return null;
                }
            } else if (!part.isEmpty() && !part.equals(".")) {
                parts.addLast(part);
            }
        }
        return String.join("/", parts);
    }

    public boolean contains(String path) {
        return paths.contains(path);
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
