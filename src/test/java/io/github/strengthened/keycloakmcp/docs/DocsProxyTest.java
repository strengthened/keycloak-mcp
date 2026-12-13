package io.github.strengthened.keycloakmcp.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.github.strengthened.keycloakmcp.docs.DocsHttp.Kind;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.api.trace.TracerProvider;
import io.quarkiverse.mcp.server.ToolCallException;

/**
 * With a proxy set, the docs client reaches URLs on a host that doesn't resolve ({@code github.invalid}) through
 * {@link FakeGitHub} acting as the proxy; hosts in the no-proxy list are reached directly.
 */
class DocsProxyTest {

    static final String TAGS = "/git/matching-refs/tags/26.8.";

    FakeGitHub github;

    @BeforeEach
    void start() {
        github = new FakeGitHub();
        github.start();
    }

    @AfterEach
    void stop() {
        github.stop();
    }

    DocsHttp http(List<String> noProxy) {
        return new DocsHttp("http://github.invalid/api", "http://github.invalid/raw", Duration.ofSeconds(5),
                Duration.ofSeconds(5), null,
                new DocsProxySelector("localhost:" + github.port(), noProxy), new SimpleMeterRegistry(),
                TracerProvider.noop().get("test"));
    }

    @Test
    void requestsGoThroughTheProxy() {
        String body = new String(http(List.of()).get(Kind.TAGS, TAGS));

        assertTrue(body.contains("refs/tags/26.8.2"), body);
        assertEquals(List.of("http://github.invalid/api" + TAGS), github.requests());
    }

    @Test
    void noProxyHostsAreReachedDirectly() {
        for (List<String> noProxy : List.of(List.of("example.org", "github.invalid"), List.of(" .INVALID "))) {
            ToolCallException e = assertThrows(ToolCallException.class, () -> http(noProxy).get(Kind.TAGS, TAGS));

            assertEquals("Keycloak docs unavailable: github.invalid could not be reached. Without access to github.invalid, "
                    + "set MCP_DOCS_ENABLED=false, set MCP_DOCS_DIR to a directory of docs, or set MCP_DOCS_API_URL and "
                    + "MCP_DOCS_RAW_URL to a mirror.",
                    e.getMessage());
        }
        assertEquals(List.of(), github.requests());
    }

    @Test
    void aSuffixMatchesOnlyTheEndOfTheHost() {
        // ".github.invalid" is no suffix of "github.invalid" itself, so the request still goes through the proxy
        http(List.of(".github.invalid", "invalid")).get(Kind.TAGS, TAGS);

        assertEquals(1, github.requests().size());
    }

    @Test
    void aProxyWithoutAPortIsRejected() {
        for (String proxy : List.of("proxy.corp", "http://proxy.corp:3128", "proxy.corp:3128/x")) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> new DocsProxySelector(proxy, List.of()));

            assertEquals("MCP_DOCS_PROXY must be host:port, got " + proxy, e.getMessage());
        }
    }
}
