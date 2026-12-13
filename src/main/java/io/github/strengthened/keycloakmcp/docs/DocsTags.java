package io.github.strengthened.keycloakmcp.docs;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.docs.DocsHttp.Kind;
import io.quarkiverse.mcp.server.ToolCallException;

/**
 * Resolves a Keycloak version to the release tag whose docs are served: the tag equal to its leading
 * {@code major.minor.patch}, else the newest tag of the minor by number. Tag lists are cached per minor for an hour.
 */
@Singleton
public class DocsTags {

    static final Duration TTL = Duration.ofHours(1);
    private static final Pattern RELEASE = Pattern.compile("^(\\d{1,6})\\.(\\d{1,6})(?:\\.(\\d{1,6}))?");

    /** {@code version} as asked or connected, {@code tag} whose docs are served, and whether the two name one release. */
    public record Tag(String version, String tag, boolean exactMatch) {

        /** The patch of {@code version}: {@code 12} for {@code 26.2.12}, {@code 0} for {@code 26.8}. */
        public int patch() {
            Matcher release = RELEASE.matcher(version);
            return release.find() && release.group(3) != null ? Integer.parseInt(release.group(3)) : 0;
        }
    }

    private record Minor(int major, int minor) {
        String prefix() {
            return major + "." + minor + ".";
        }
    }

    private record Patches(List<Integer> patches, Instant expires) {
    }

    private final DocsHttp http;
    private final ObjectMapper json;
    private final Clock clock;
    private final Map<Minor, Patches> cache = new HashMap<>();

    @Inject
    DocsTags(DocsHttp http, ObjectMapper json) {
        this(http, json, Clock.systemUTC());
    }

    DocsTags(DocsHttp http, ObjectMapper json, Clock clock) {
        this.http = http;
        this.json = json;
        this.clock = clock;
    }

    public Tag resolve(String version) {
        Matcher release = RELEASE.matcher(version);
        if (!release.find()) {
            throw new ToolCallException("No Keycloak docs for version " + version + ": not a release version");
        }
        Minor minor = new Minor(Integer.parseInt(release.group(1)), Integer.parseInt(release.group(2)));
        int patch = release.group(3) == null ? 0 : Integer.parseInt(release.group(3));
        List<Integer> patches = patches(minor);
        if (patches.isEmpty()) {
            throw new ToolCallException("No Keycloak docs for version " + version + ": no release tag "
                    + minor.prefix() + "x");
        }
        boolean exact = patches.contains(patch);
        int chosen = exact ? patch : patches.stream().mapToInt(Integer::intValue).max().orElseThrow();
        return new Tag(version, minor.prefix() + chosen, exact);
    }

    /** Forgets every cached tag list. */
    void clear() {
        synchronized (cache) {
            cache.clear();
        }
    }

    private List<Integer> patches(Minor minor) {
        Patches cached;
        synchronized (cache) {
            cached = cache.get(minor);
            if (cached != null && clock.instant().isBefore(cached.expires())) {
                return cached.patches();
            }
        }
        // shortcut: concurrent misses on one minor may both fetch; harmless, as both write the same list
        List<Integer> patches;
        try {
            patches = fetch(minor);
        } catch (ToolCallException e) {
            if (cached == null) {
                throw e;
            }
            // an expired list beats no list; its expiry stays, so the next call tries the refresh again
            return cached.patches();
        }
        synchronized (cache) {
            cache.put(minor, new Patches(patches, clock.instant().plus(TTL)));
        }
        return patches;
    }

    /** The patch numbers of the minor's {@code major.minor.patch} tags; other tags of the minor are not releases. */
    private List<Integer> fetch(Minor minor) {
        byte[] body = http.get(Kind.TAGS, "/git/matching-refs/tags/" + minor.prefix());
        Pattern tag = Pattern.compile("^refs/tags/" + Pattern.quote(minor.prefix()) + "(\\d+)$");
        List<Integer> patches = new ArrayList<>();
        try {
            for (JsonNode ref : json.readTree(body)) {
                Matcher matcher = tag.matcher(ref.path("ref").asText());
                if (matcher.matches()) {
                    patches.add(Integer.parseInt(matcher.group(1)));
                }
            }
        } catch (IOException e) {
            throw new ToolCallException("Keycloak docs unavailable: the tag list of " + minor.prefix()
                    + "x is not JSON");
        }
        return List.copyOf(patches);
    }
}
