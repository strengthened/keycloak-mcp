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
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.quarkiverse.mcp.server.ToolCallException;

/**
 * The docs client against {@link FakeGitHub}: GitHub's answers become tool errors naming the host, bodies are capped,
 * redirects are not followed, and each request is timed and traced by kind, never by doc path.
 */
class DocsHttpTest {

    static final String PREFIX = "Keycloak docs unavailable: localhost ";
    static final String HINT = ". Without access to localhost, set MCP_DOCS_ENABLED=false, or set MCP_DOCS_API_URL and "
            + "MCP_DOCS_RAW_URL to a mirror.";

    FakeGitHub github;
    SimpleMeterRegistry registry;
    InMemorySpanExporter spans;
    DocsHttp http;

    @BeforeEach
    void start() {
        github = new FakeGitHub();
        github.start();
        registry = new SimpleMeterRegistry();
        spans = InMemorySpanExporter.create();
        http = new DocsHttp(github.apiUrl(), github.rawUrl(), Duration.ofMillis(500), Duration.ofMillis(500), null, null,
                registry, tracer());
    }

    Tracer tracer() {
        return SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(spans)).build().get("test");
    }

    @AfterEach
    void stop() {
        github.stop();
    }

    @Test
    void readsTheApiWithGitHubsMediaType() {
        String body = new String(http.get(Kind.TAGS, "/git/matching-refs/tags/26.8."));

        assertTrue(body.contains("refs/tags/26.8.2"), body);
        assertEquals(List.of("/api/git/matching-refs/tags/26.8."), github.requests());
        assertEquals(List.of("application/vnd.github+json"), github.acceptHeaders());
    }

    @Test
    void rateLimitNamesTheResetTime() {
        github.rateLimited(true);

        ToolCallException e = assertThrows(ToolCallException.class,
                () -> http.get(Kind.TAGS, "/git/matching-refs/tags/26.8."));

        assertEquals(PREFIX + "answered 403 (GitHub API rate limit, resets at 2026-01-01T00:00:00Z)", e.getMessage());
    }

    @Test
    void otherStatusesNameTheStatus() {
        ToolCallException e = assertThrows(ToolCallException.class, () -> http.get(Kind.FILE, "/9.9.9/docs/x.adoc"));

        assertEquals(PREFIX + "answered 404", e.getMessage());
    }

    @Test
    void aStalledAnswerTimesOut() {
        github.stall();

        ToolCallException e = assertThrows(ToolCallException.class, () -> http.get(Kind.FILE, "/test/big/1"));

        assertEquals(PREFIX + "timed out" + HINT, e.getMessage());
    }

    @Test
    void aRefusedConnectionCouldNotBeReached() {
        github.stop();

        ToolCallException e = assertThrows(ToolCallException.class, () -> http.get(Kind.FILE, "/test/big/1"));

        assertEquals(PREFIX + "could not be reached" + HINT, e.getMessage());
    }

    @Test
    void aResetConnectionIsNamed() {
        DocsHttp resetting = new DocsHttp(github.resetUrl(), github.resetUrl(), Duration.ofMillis(500), Duration.ofMillis(500),
                null, null,
                registry, tracer());

        ToolCallException e = assertThrows(ToolCallException.class,
                () -> resetting.get(Kind.FILE, "/9.9.9/docs/secret-looking-path.adoc"));

        assertEquals(PREFIX + "connection was reset" + HINT, e.getMessage());
        assertTrue(!e.getMessage().contains("secret-looking-path"), e.getMessage());
        assertEquals(1, count("file", "reset"));
        assertEquals("reset", spans.getFinishedSpanItems().get(0).getAttributes()
                .get(AttributeKey.stringKey("error.type")));
    }

    @Test
    void bodiesAboveTheCapFail() {
        assertEquals(1024 * 1024, http.get(Kind.FILE, "/test/big/" + 1024 * 1024).length);

        ToolCallException e = assertThrows(ToolCallException.class,
                () -> http.get(Kind.FILE, "/test/big/" + (1024 * 1024 + 1)));

        assertEquals(PREFIX + "sent more than 1 MB", e.getMessage());
    }

    @Test
    void redirectsAreNotFollowed() {
        ToolCallException e = assertThrows(ToolCallException.class, () -> http.get(Kind.FILE, "/test/redirect"));

        assertEquals(PREFIX + "answered 302", e.getMessage());
        assertEquals(List.of("/raw/test/redirect"), github.requests());
    }

    @Test
    void requestsAreTimedByHostKindAndStatus() {
        http.get(Kind.FILE, "/test/big/1");
        assertThrows(ToolCallException.class, () -> http.get(Kind.FILE, "/9.9.9/docs/secret-looking-path.adoc"));
        github.stop();
        assertThrows(ToolCallException.class, () -> http.get(Kind.TAGS, "/git/matching-refs/tags/26.8."));

        assertEquals(1, count("file", "200"));
        assertEquals(1, count("file", "404"));
        assertEquals(1, count("tags", "unreachable"));
        String tags = registry.getMeters().toString();
        assertTrue(!tags.contains("secret-looking-path") && !tags.contains("9.9.9"), tags);
    }

    @Test
    void requestsAreClientSpansNamedByKind() {
        http.get(Kind.FILE, "/test/big/1");
        github.stall();
        assertThrows(ToolCallException.class, () -> http.get(Kind.TREE, "/git/trees/26.8.2:docs?recursive=1"));

        List<SpanData> finished = spans.getFinishedSpanItems();
        assertEquals(List.of("GET docs file", "GET docs tree"), finished.stream().map(SpanData::getName).toList());
        SpanData ok = finished.get(0);
        assertEquals(SpanKind.CLIENT, ok.getKind());
        assertEquals("GET", ok.getAttributes().get(AttributeKey.stringKey("http.request.method")));
        assertEquals(github.rawUrl() + "/test/big/1", ok.getAttributes().get(AttributeKey.stringKey("url.full")));
        assertEquals("/{tag}/docs/{path}", ok.getAttributes().get(AttributeKey.stringKey("url.template")));
        assertEquals("localhost", ok.getAttributes().get(AttributeKey.stringKey("server.address")));
        assertEquals(200L, ok.getAttributes().get(AttributeKey.longKey("http.response.status_code")));
        SpanData failed = finished.get(1);
        assertEquals(StatusCode.ERROR, failed.getStatus().getStatusCode());
        assertEquals("timeout", failed.getAttributes().get(AttributeKey.stringKey("error.type")));
        assertEquals("/git/trees/{tag}:docs", failed.getAttributes().get(AttributeKey.stringKey("url.template")));
    }

    long count(String kind, String status) {
        var timer = registry.find("keycloak.mcp.docs.requests").tags("host", "localhost", "kind", kind, "status", status)
                .timer();
        return timer == null ? 0 : timer.count();
    }
}
