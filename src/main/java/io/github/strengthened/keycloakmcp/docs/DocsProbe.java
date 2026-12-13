package io.github.strengthened.keycloakmcp.docs;

import java.util.Optional;

import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;

import io.github.strengthened.keycloakmcp.docs.DocsHttp.Kind;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkus.logging.Log;
import io.quarkus.runtime.StartupEvent;

/**
 * Asks the docs API one question at startup, in the background, so a host that cannot be reached shows up as one
 * warning at once and is held down before the first tool call. The question is the tag list of release {@code 0.0.},
 * which GitHub answers with an empty list and which counts as one request of its unauthenticated limit. With docs off
 * or the network off it asks nothing.
 */
@Singleton
public class DocsProbe {

    private final DocsConfig config;
    private final DocsHttp http;

    DocsProbe(DocsConfig config, DocsHttp http) {
        this.config = config;
        this.http = http;
    }

    void onStart(@Observes StartupEvent event) {
        Thread.ofVirtual().name("docs-probe").start(() -> check().ifPresent(Log::warn));
    }

    /** @return the warning to log, empty when docs are off or the host answers */
    Optional<String> check() {
        if (!config.enabled() || !config.network()) {
            return Optional.empty();
        }
        try {
            http.get(Kind.TAGS, "/git/matching-refs/tags/0.0.");
            return Optional.empty();
        } catch (ToolCallException e) {
            return Optional.of(e.getMessage());
        }
    }
}
