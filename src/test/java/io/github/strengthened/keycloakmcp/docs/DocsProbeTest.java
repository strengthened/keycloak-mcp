package io.github.strengthened.keycloakmcp.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.github.strengthened.keycloakmcp.docs.DocsHttp.Kind;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.api.trace.TracerProvider;

/** The startup check asks the tag API one question and reports the answer as a warning, or as nothing. */
class DocsProbeTest {

    FakeGitHub github;
    DocsHttp http;

    @BeforeEach
    void start() {
        github = new FakeGitHub();
        github.start();
        Duration timeout = Duration.ofMillis(500);
        http = new DocsHttp(github.apiUrl(), github.rawUrl(), timeout, timeout, null, null, new SimpleMeterRegistry(),
                TracerProvider.noop().get("test"));
    }

    @AfterEach
    void stop() {
        github.stop();
    }

    @Test
    void aReachableHostGivesNoWarning() {
        assertEquals(Optional.empty(), new DocsProbe(config(true), http).check());

        assertEquals(List.of("/api/git/matching-refs/tags/0.0."), github.requests());
    }

    @Test
    void anUnreachableHostGivesTheHintAndIsHeldDown() {
        github.stop();

        String warning = new DocsProbe(config(true), http).check().orElseThrow();

        assertTrue(warning.startsWith("Keycloak docs unavailable: localhost could not be reached"), warning);
        assertTrue(warning.contains("MCP_DOCS_ENABLED=false"), warning);
        String next = assertThrowsMessage();
        assertTrue(next.contains("(not retried until"), next);
    }

    @Test
    void networkOffMakesNoRequest() {
        assertEquals(Optional.empty(), new DocsProbe(config(true, false), http).check());

        assertEquals(List.of(), github.requests());
    }

    @Test
    void docsOffMakeNoRequest() {
        assertEquals(Optional.empty(), new DocsProbe(config(false), http).check());

        assertEquals(List.of(), github.requests());
    }

    private String assertThrowsMessage() {
        try {
            http.get(Kind.TAGS, "/git/matching-refs/tags/26.8.");
        } catch (RuntimeException e) {
            return e.getMessage();
        }
        throw new AssertionError("the host answered");
    }

    private static DocsConfig config(boolean enabled) {
        return config(enabled, true);
    }

    private static DocsConfig config(boolean enabled, boolean network) {
        return (DocsConfig) Proxy.newProxyInstance(DocsConfig.class.getClassLoader(),
                new Class<?>[] { DocsConfig.class }, (proxy, method, args) -> method.getName().equals("network")
                        ? network
                        : enabled);
    }
}
