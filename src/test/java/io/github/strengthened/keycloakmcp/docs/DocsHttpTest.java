package io.github.strengthened.keycloakmcp.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.github.strengthened.keycloakmcp.docs.DocsHttp.Kind;
import io.github.strengthened.keycloakmcp.docs.DocsTagsTest.MutableClock;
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
    static final String HINT = ". Without access to localhost, set MCP_DOCS_ENABLED=false, set MCP_DOCS_DIR to a directory "
            + "of docs, or set MCP_DOCS_API_URL and MCP_DOCS_RAW_URL to a mirror.";

    FakeGitHub github;
    SimpleMeterRegistry registry;
    InMemorySpanExporter spans;
    DocsHttp http;
    MutableClock clock = new MutableClock();

    @BeforeEach
    void start() {
        github = new FakeGitHub();
        github.start();
        registry = new SimpleMeterRegistry();
        spans = InMemorySpanExporter.create();
        clock.now = Instant.parse("2025-12-31T23:30:00Z");
        http = new DocsHttp(github.apiUrl(), github.rawUrl(), Duration.ofMillis(500), Duration.ofMillis(500), null,
                null, registry, tracer(), clock);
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
        assertEquals(2, count("file", "reset"));
        assertEquals("reset", spans.getFinishedSpanItems().get(0).getAttributes()
                .get(AttributeKey.stringKey("error.type")));
    }

    @Test
    void aTimedOutHostFailsAtOnceUntilTheWindowEnds() {
        github.stall();
        assertThrows(ToolCallException.class, () -> http.get(Kind.FILE, "/test/big/1"));
        github.reset();

        ToolCallException e = assertThrows(ToolCallException.class, () -> http.get(Kind.FILE, "/test/big/1"));

        assertEquals(PREFIX + "timed out (not retried until 2025-12-31T23:31:00Z)" + HINT, e.getMessage());
        assertEquals(List.of(), github.requests());
        assertEquals(1, count("file", "down"));
        assertEquals("down", spans.getFinishedSpanItems().get(1).getAttributes()
                .get(AttributeKey.stringKey("error.type")));
        clock.advance(Duration.ofSeconds(60));
        assertEquals(1, http.get(Kind.FILE, "/test/big/1").length);
        assertEquals(List.of("/raw/test/big/1"), github.requests());
    }

    @Test
    void aRateLimitHoldsTheHostUntilItsResetTime() {
        github.rateLimited(true);
        assertThrows(ToolCallException.class, () -> http.get(Kind.TAGS, "/git/matching-refs/tags/26.8."));
        github.rateLimited(false);

        ToolCallException e = assertThrows(ToolCallException.class,
                () -> http.get(Kind.TAGS, "/git/matching-refs/tags/26.8."));

        assertEquals(PREFIX + "answered 403 (GitHub API rate limit, resets at 2026-01-01T00:00:00Z)"
                + " (not retried until 2026-01-01T00:00:00Z)", e.getMessage());
        assertEquals(1, github.requests().size());
        clock.now = Instant.parse("2026-01-01T00:00:00Z");
        assertTrue(new String(http.get(Kind.TAGS, "/git/matching-refs/tags/26.8.")).contains("refs/tags/26.8.2"));
    }

    @Test
    void aMissingFileHoldsNothing() {
        assertThrows(ToolCallException.class, () -> http.get(Kind.FILE, "/9.9.9/docs/x.adoc"));
        assertThrows(ToolCallException.class, () -> http.get(Kind.FILE, "/9.9.9/docs/x.adoc"));

        assertEquals(2, github.requests().size());
        assertEquals(2, count("file", "404"));
    }

    @Test
    void aDownApiHostDoesNotBlockTheRawHost() {
        DocsHttp split = new DocsHttp("http://127.0.0.1:1/api", github.rawUrl(), Duration.ofMillis(500),
                Duration.ofMillis(500), null, null, registry, tracer(), clock);
        assertThrows(ToolCallException.class, () -> split.get(Kind.TAGS, "/git/matching-refs/tags/26.8."));

        ToolCallException e = assertThrows(ToolCallException.class,
                () -> split.get(Kind.TAGS, "/git/matching-refs/tags/26.8."));

        assertTrue(e.getMessage().startsWith("Keycloak docs unavailable: 127.0.0.1 could not be reached (not retried"),
                e.getMessage());
        assertEquals(1, split.get(Kind.FILE, "/test/big/1").length);
    }

    @Test
    void aSingleResetStillAnswers() {
        github.resetFirst(1);

        assertEquals(1, viaResetListener().get(Kind.FILE, "/test/big/1").length);

        assertEquals(List.of("/raw/test/big/1"), github.requests());
    }

    @Test
    void aResetIsRetriedOnceThenHoldsTheHost() {
        DocsHttp retrying = viaResetListener();

        ToolCallException e = assertThrows(ToolCallException.class, () -> retrying.get(Kind.FILE, "/test/big/1"));
        ToolCallException again = assertThrows(ToolCallException.class, () -> retrying.get(Kind.FILE, "/test/big/1"));

        assertEquals(PREFIX + "connection was reset" + HINT, e.getMessage());
        assertEquals(2, count("file", "reset"));
        assertEquals(1, count("file", "down"));
        assertTrue(again.getMessage().contains("(not retried until"), again.getMessage());
        assertEquals(List.of(), github.requests());
    }

    @Test
    void aTimeoutIsNotRetried() {
        github.stall();

        assertThrows(ToolCallException.class, () -> http.get(Kind.FILE, "/test/big/1"));

        assertEquals(1, github.requests().size());
        assertEquals(1, count("file", "timeout"));
    }

    private DocsHttp viaResetListener() {
        return new DocsHttp(github.resetUrl() + "/api", github.resetUrl() + "/raw", Duration.ofMillis(500),
                Duration.ofMillis(500), null, null, registry, tracer(), clock);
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
