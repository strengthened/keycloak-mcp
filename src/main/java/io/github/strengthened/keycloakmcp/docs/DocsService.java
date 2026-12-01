package io.github.strengthened.keycloakmcp.docs;

import java.io.IOException;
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
import io.github.strengthened.keycloakmcp.model.DocTopics;
import io.github.strengthened.keycloakmcp.service.RealmService;
import io.quarkiverse.mcp.server.ToolCallException;

/**
 * The docs operations the tools call. Caches the connected version for 10 minutes and the last 4 indexes read; a
 * tag's index never changes. Concurrent misses on one key may fetch twice, which is harmless.
 */
@Singleton
public class DocsService {

    static final Duration VERSION_TTL = Duration.ofMinutes(10);
    static final int INDEXES = 4;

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
    private final Map<String, DocsIndex> indexes = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, DocsIndex> eldest) {
            return size() > INDEXES;
        }
    };

    /** The index of {@code version}'s tag, or of the connected version's when {@code version} is null. */
    public DocTopics listDocs(String query, String version) {
        Tag tag = tag(version);
        DocsIndex index = index(tag.tag());
        return new DocTopics(tag.version(), tag.tag(), tag.exactMatch(),
                query == null ? index.topics() : index.matching(query));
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
