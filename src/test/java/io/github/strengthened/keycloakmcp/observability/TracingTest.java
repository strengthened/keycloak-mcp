package io.github.strengthened.keycloakmcp.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;

import io.github.strengthened.keycloakmcp.McpClients;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/**
 * With the SDK on, the MCP and Admin API spans reach the exporter without query strings, path ids, the MCP session
 * id or error messages. In quarkus-mcp-server 2.1.0 the Admin API spans are separate traces.
 */
@QuarkusTest
@TestProfile(TracingProfile.class)
class TracingTest {

    static final String MARKER = "marker-q7z";
    static final AttributeKey<String> URL_FULL = AttributeKey.stringKey("url.full");

    @Inject
    InMemorySpanExporter spans;
    @Inject
    Keycloak keycloak;
    @Inject
    OpenTelemetry openTelemetry;

    @Test
    void exportedSpansAreRedacted() throws Exception {
        String userId = keycloak.realm("acme").users().searchByUsername("jdoe", true).getFirst().getId();
        spans.reset();
        McpClients.connected().when()
                .toolsCall("searchUsers", Map.of("realm", "acme", "search", MARKER), r -> {
                })
                .toolsCall("getUser", Map.of("realm", "acme", "userId", userId), r -> {
                })
                .thenAssertResults();
        McpClients.connected().when()
                .toolsCall("madeUpToolForTracing").withErrorAssert(e -> {
                }).send()
                .thenAssertResults();

        List<SpanData> exported = await(s -> s.stream().anyMatch(span -> span.getName().equals("tools/call getUser"))
                && s.stream().anyMatch(span -> String.valueOf(span.getAttributes().get(URL_FULL)).endsWith("/{id}"))
                && s.stream().anyMatch(span -> span.getName().equals("tools/call madeUpToolForTracing")));

        List<SpanData> clients = exported.stream().filter(s -> s.getKind() == SpanKind.CLIENT).toList();
        assertTrue(clients.stream().anyMatch(s -> String.valueOf(s.getAttributes().get(URL_FULL))
                .endsWith("/admin/realms/{realm}/users/{id}")), clients.toString());
        for (SpanData span : exported) {
            String text = span.getAttributes().toString() + span.getEvents();
            assertFalse(text.contains(MARKER), text);
            assertFalse(text.contains(userId), text);
            Set<String> keys = span.getAttributes().asMap().keySet().stream().map(AttributeKey::getKey)
                    .collect(java.util.stream.Collectors.toSet());
            assertFalse(keys.contains("mcp.session.id"), keys.toString());
            assertFalse(keys.contains("rpc.jsonrpc.error_message"), keys.toString());
            assertFalse(keys.contains("url.query"), keys.toString());
            span.getEvents().forEach(e -> {
                assertFalse(e.getAttributes().asMap().keySet().stream()
                        .anyMatch(k -> k.getKey().equals("exception.message")
                                || k.getKey().equals("exception.stacktrace")),
                        e.toString());
            });
        }
        for (SpanData span : clients) {
            assertFalse(span.getAttributes().toString().contains("/acme"), span.toString());
        }
    }

    @Test
    void onlyTheW3cTraceContextIsPropagated() {
        // The admin client injects these fields into every outbound request; baggage is not among them
        assertEquals(Set.of("traceparent", "tracestate"),
                Set.copyOf(openTelemetry.getPropagators().getTextMapPropagator().fields()));
    }

    List<SpanData> await(Predicate<List<SpanData>> done) throws InterruptedException {
        for (int i = 0; i < 100 && !done.test(spans.getFinishedSpanItems()); i++) {
            Thread.sleep(100);
        }
        List<SpanData> exported = spans.getFinishedSpanItems();
        assertTrue(done.test(exported), exported.toString());
        return exported;
    }
}
