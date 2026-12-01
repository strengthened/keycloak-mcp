package io.github.strengthened.keycloakmcp.docs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.docs.DocsHttp.Kind;
import io.github.strengthened.keycloakmcp.docs.DocsTags.Tag;
import io.github.strengthened.keycloakmcp.model.DocPage;
import io.github.strengthened.keycloakmcp.model.DocTopics;
import io.github.strengthened.keycloakmcp.service.RealmService;
import io.quarkiverse.mcp.server.ToolCallException;

/**
 * The docs operations the tools call. Caches the connected version for 10 minutes, the last 4 indexes and the
 * last 200 files read; a tag's index and files never change. Concurrent misses on one key may fetch twice, which is harmless.
 */
@Singleton
public class DocsService {

    static final Duration VERSION_TTL = Duration.ofMinutes(10);
    static final int INDEXES = 4;
    static final int FILES = 200;
    static final int PAGE = 40_000;
    static final String SOURCE = "https://github.com/keycloak/keycloak/blob/";

    @Inject
    DocsConfig config;
    @Inject
    DocsHttp http;
    @Inject
    DocsTags tags;
    @Inject
    ObjectMapper json;
    @Inject
    RealmService realms;

    private String connected;
    private Instant connectedExpires = Instant.MIN;
    private final Map<String, DocsIndex> indexes = lru(INDEXES);
    private final Map<String, String> files = lru(FILES);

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
        if (path.contains("..") || path.startsWith("/") || path.matches(".*[?#%].*") || !index.contains(path)) {
            throw new ToolCallException("No doc " + path + " in Keycloak " + tag.tag() + "; use listDocs to find one");
        }
        String content = file(tag.tag(), path);
        // shortcut: offsets count UTF-16 chars, so a page may split a surrogate pair; upgrade if docs gain emoji
        int start = Math.min(offset, content.length());
        int end = Math.min(start + PAGE, content.length());
        return new DocPage(tag.version(), tag.tag(), tag.exactMatch(), path, DocsIndex.title(path, content),
                SOURCE + tag.tag() + "/docs/" + path, index.includes(path, content), content.substring(start, end),
                end < content.length() ? end : null);
    }

    /** The docs tag of {@code version}, or empty when docs are off or the tag can't be resolved. */
    public Optional<Tag> tagFor(String version) {
        if (!config.enabled()) {
            return Optional.empty();
        }
        try {
            return Optional.of(tags.resolve(version));
        } catch (ToolCallException e) {
            return Optional.empty();
        }
    }

    /** Forgets the connected version, the tag lists and the indexes, so the next call fetches them again. */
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
    }

    private Tag tag(String version) {
        return tags.resolve(version == null ? connectedVersion() : version);
    }

    private String connectedVersion() {
        synchronized (this) {
            if (Instant.now().isBefore(connectedExpires)) {
                return connected;
            }
        }
        String version = realms.version();
        synchronized (this) {
            connected = version;
            connectedExpires = Instant.now().plus(VERSION_TTL);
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
        String content = new String(http.get(Kind.FILE, "/" + tag + "/docs/" + path), StandardCharsets.UTF_8);
        synchronized (files) {
            files.put(key, content);
        }
        return content;
    }

    private DocsIndex index(String tag) {
        synchronized (indexes) {
            DocsIndex cached = indexes.get(tag);
            if (cached != null) {
                return cached;
            }
        }
        byte[] body = http.get(Kind.TREE, "/git/trees/" + tag + ":docs?recursive=1");
        DocsIndex index;
        try {
            index = DocsIndex.of(json.readTree(body));
        } catch (IOException e) {
            throw new ToolCallException("Keycloak docs unavailable: the index of " + tag + " is not JSON");
        }
        synchronized (indexes) {
            indexes.put(tag, index);
        }
        return index;
    }
}
