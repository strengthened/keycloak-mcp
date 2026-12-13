package io.github.strengthened.keycloakmcp.docs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.docs.DocsHttp.Kind;
import io.github.strengthened.keycloakmcp.docs.DocsTags.Tag;
import io.github.strengthened.keycloakmcp.model.DocPage;
import io.github.strengthened.keycloakmcp.model.DocTopics;
import io.github.strengthened.keycloakmcp.model.ReleaseNotes;
import io.github.strengthened.keycloakmcp.model.ServerVersion;
import io.github.strengthened.keycloakmcp.service.RealmService;
import io.quarkiverse.mcp.server.ToolCallException;

/**
 * The docs operations the tools call. Caches the connected version for 10 minutes, the last 4 indexes and the
 * last 200 files read; a tag's index and files never change. Concurrent misses on one key may fetch twice, which is harmless.
 */
@Singleton
public class DocsService {

    static final Duration VERSION_TTL = Duration.ofMinutes(10);
    static final int MAX_INDEXES = 4;
    static final int MAX_FILES = 200;
    static final int PAGE = 40_000;
    static final String NOTES = "documentation/release_notes/topics/";
    static final String SOURCE = "https://github.com/keycloak/keycloak/blob/";

    @Inject
    DocsConfig config;
    @Inject
    DocsHttp http;
    @Inject
    DocsDir dir;
    @Inject
    DocsTags tags;
    @Inject
    ObjectMapper json;
    @Inject
    RealmService realms;
    Clock clock = Clock.systemUTC();

    private String connected;
    private Instant connectedExpires = Instant.MIN;
    private final Map<String, DocsIndex> indexes = lru(MAX_INDEXES);
    private final Map<String, String> files = lru(MAX_FILES);

    /** A map that drops its least recently used entry beyond {@code max}; callers synchronize on it. */
    private static <V> Map<String, V> lru(int max) {
        return new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > max;
            }
        };
    }

    /** The index of {@code version}'s tag, or of the connected version's when {@code version} is null. */
    public DocTopics listDocs(String query, String version) {
        Tag tag = tag(version);
        DocsIndex index = index(tag.tag());
        return new DocTopics(tag.version(), tag.tag(), tag.exactMatch(),
                query == null ? index.topics() : index.matching(query));
    }

    /**
     * The page of an index path from {@code offset}, at {@code version}'s tag or the connected version's. A path
     * that is not in the index, or that could leave {@code docs/}, fails before any file request.
     */
    public DocPage doc(String path, String version, int offset) {
        Tag tag = tag(version);
        DocsIndex index = index(tag.tag());
        String content = checkedFile(tag, index, path);
        // shortcut: offsets count UTF-16 chars, so a page may split a surrogate pair; upgrade if docs gain emoji
        int start = Math.min(offset, content.length());
        int end = Math.min(start + PAGE, content.length());
        return new DocPage(tag.version(), tag.tag(), tag.exactMatch(), path, DocsIndex.title(path, content),
                SOURCE + tag.tag() + "/docs/" + path, index.includes(path, content), content.substring(start, end),
                end < content.length() ? end : null);
    }

    /** The whole file of an index path at the connected version's tag, with the checks of {@link #doc}. */
    public String topic(String path) {
        Tag tag = tag(null);
        return checkedFile(tag, index(tag.tag()), path);
    }

    /** A doc path that is not in the tag's index, or that could leave {@code docs/}. */
    public static class UnknownDoc extends ToolCallException {
        private static final long serialVersionUID = 1L;

        UnknownDoc(String path, String tag) {
            super("No doc " + path + " in Keycloak " + tag + "; use listDocs to find one");
        }
    }

    private String checkedFile(Tag tag, DocsIndex index, String path) {
        if (path.contains("..") || path.startsWith("/") || path.chars().anyMatch(c -> "?#%".indexOf(c) >= 0)
                || !index.contains(path)) {
            throw new UnknownDoc(path, tag.tag());
        }
        return file(tag.tag(), path);
    }

    /**
     * The release note files of {@code version}'s minor whose patch is at most the version's, newest first, from its
     * tag's index: {@code 26_4_6.adoc} and {@code 26_4_0.adoc} for 26.4.6.
     */
    public ReleaseNotes releaseNotes(String version) {
        Tag tag = tag(version);
        String minor = tag.tag().substring(0, tag.tag().lastIndexOf('.') + 1).replace('.', '_');
        Pattern note = Pattern.compile(Pattern.quote(NOTES + minor) + "(\\d+)\\.adoc");
        List<ReleaseNotes.Note> notes = index(tag.tag()).topics().stream()
                .map(topic -> note.matcher(topic.path()))
                .filter(matcher -> matcher.matches() && Integer.parseInt(matcher.group(1)) <= tag.patch())
                .sorted(Comparator.comparingInt((Matcher matcher) -> Integer.parseInt(matcher.group(1))).reversed())
                .map(matcher -> new ReleaseNotes.Note(matcher.group(), file(tag.tag(), matcher.group())))
                .toList();
        return new ReleaseNotes(tag.version(), tag.tag(), tag.exactMatch(), notes);
    }

    /** {@code version} with its docs tag, which is null when docs are off or the tag can't be resolved. */
    public ServerVersion serverVersion(String version) {
        return tagFor(version).map(tag -> new ServerVersion(version, tag.tag(), tag.exactMatch()))
                .orElse(new ServerVersion(version, null, null));
    }

    private Optional<Tag> tagFor(String version) {
        if (!config.enabled()) {
            return Optional.empty();
        }
        try {
            return Optional.of(tags.resolve(version));
        } catch (ToolCallException e) {
            return Optional.empty();
        }
    }

    /** Forgets the connected version, the tag lists, the indexes and the down hosts, so the next call fetches again. */
    public void clearCaches() {
        synchronized (this) {
            connectedExpires = Instant.MIN;
        }
        synchronized (indexes) {
            indexes.clear();
        }
        synchronized (files) {
            files.clear();
        }
        tags.clear();
        http.forgetDownHosts();
    }

    /** Every docs operation starts here, so with docs off none reaches GitHub. */
    private Tag tag(String version) {
        if (!config.enabled()) {
            throw new ToolCallException("Keycloak docs are off (MCP_DOCS_ENABLED=false)");
        }
        return tags.resolve(version == null ? connectedVersion() : version);
    }

    String connectedVersion() {
        synchronized (this) {
            if (clock.instant().isBefore(connectedExpires)) {
                return connected;
            }
        }
        String version = realms.version();
        synchronized (this) {
            connected = version;
            connectedExpires = clock.instant().plus(VERSION_TTL);
        }
        return version;
    }

    private String file(String tag, String path) {
        String key = tag + "/" + path;
        synchronized (files) {
            String cached = files.get(key);
            if (cached != null) {
                return cached;
            }
        }
        byte[] body = dir.has(tag) ? dir.read(tag, path) : http.get(Kind.FILE, "/" + tag + "/docs/" + path);
        String content = new String(body, StandardCharsets.UTF_8);
        synchronized (files) {
            files.put(key, content);
        }
        return content;
    }

    private DocsIndex fetchIndex(String tag) {
        byte[] body = http.get(Kind.TREE, "/git/trees/" + tag + ":docs?recursive=1");
        try {
            return DocsIndex.of(json.readTree(body));
        } catch (IOException e) {
            throw new ToolCallException("Keycloak docs unavailable: the index of " + tag + " is not JSON");
        }
    }

    private DocsIndex index(String tag) {
        synchronized (indexes) {
            DocsIndex cached = indexes.get(tag);
            if (cached != null) {
                return cached;
            }
        }
        DocsIndex index = dir.has(tag) ? DocsIndex.of(dir.entries(tag)) : fetchIndex(tag);
        synchronized (indexes) {
            indexes.put(tag, index);
        }
        return index;
    }
}
