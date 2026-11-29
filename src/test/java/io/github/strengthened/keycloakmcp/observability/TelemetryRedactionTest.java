package io.github.strengthened.keycloakmcp.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.testing.trace.TestSpanData;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;

class TelemetryRedactionTest {

    static final AttributeKey<String> URL_FULL = AttributeKey.stringKey("url.full");
    static final AttributeKey<String> URL_PATH = AttributeKey.stringKey("url.path");
    static final AttributeKey<String> URL_QUERY = AttributeKey.stringKey("url.query");
    static final AttributeKey<String> SESSION = AttributeKey.stringKey("mcp.session.id");
    static final AttributeKey<String> ERROR_MESSAGE = AttributeKey.stringKey("rpc.jsonrpc.error_message");
    static final AttributeKey<String> TOOL = AttributeKey.stringKey("gen_ai.tool.name");
    static final AttributeKey<String> EXCEPTION_TYPE = AttributeKey.stringKey("exception.type");
    static final AttributeKey<String> EXCEPTION_MESSAGE = AttributeKey.stringKey("exception.message");
    static final AttributeKey<String> EXCEPTION_STACKTRACE = AttributeKey.stringKey("exception.stacktrace");

    static SpanData span(Attributes attributes, List<EventData> events) {
        return TestSpanData.builder()
                .setSpanContext(SpanContext.create("4bf92f3577b34da6a3ce929d0e0e4736", "00f067aa0ba902b7",
                        TraceFlags.getSampled(), TraceState.getDefault()))
                .setName("GET")
                .setKind(SpanKind.CLIENT)
                .setStartEpochNanos(1)
                .setEndEpochNanos(2)
                .setHasEnded(true)
                .setStatus(StatusData.create(StatusCode.ERROR, ""))
                .setAttributes(attributes)
                .setEvents(events)
                .setTotalRecordedEvents(events.size())
                .setTotalAttributeCount(attributes.size())
                .build();
    }

    static SpanData exported(SpanData span, boolean keepPathIds) {
        InMemorySpanExporter memory = InMemorySpanExporter.create();
        new TelemetryRedaction.RedactingExporter(memory, keepPathIds).export(List.of(span));
        return memory.getFinishedSpanItems().getFirst();
    }

    @Test
    void urlsLoseTheQueryAndThePathIds() {
        SpanData out = exported(span(Attributes.of(
                URL_FULL, "http://kc:8080/admin/realms/acme/users?search=*jdoe@corp.example*&max=50",
                URL_PATH, "/admin/realms/acme/users/0b2c",
                URL_QUERY, "search=*jdoe@corp.example*"), List.of()), false);

        assertEquals("http://kc:8080/admin/realms/{realm}/users", out.getAttributes().get(URL_FULL));
        assertEquals("/admin/realms/{realm}/users/{id}", out.getAttributes().get(URL_PATH));
        assertNull(out.getAttributes().get(URL_QUERY));
    }

    @Test
    void keepingPathIdsStillDropsTheQuery() {
        SpanData out = exported(span(Attributes.of(
                URL_FULL, "https://kc/admin/realms/acme/users/0b2c?briefRepresentation=true"), List.of()), true);

        assertEquals("https://kc/admin/realms/acme/users/0b2c", out.getAttributes().get(URL_FULL));
    }

    @Test
    void sessionIdAndErrorMessageAreDropped() {
        SpanData out = exported(span(Attributes.of(
                SESSION, "ZGY4Yjc3ZDYtOTVkYi00NjlhLTk5MjItNDQ5YjNkZmViNDM3",
                ERROR_MESSAGE, "Invalid tool name: jdoe@corp.example",
                TOOL, "searchUsers"), List.of()), false);

        assertNull(out.getAttributes().get(SESSION));
        assertNull(out.getAttributes().get(ERROR_MESSAGE));
        assertEquals("searchUsers", out.getAttributes().get(TOOL));
        assertEquals(1, out.getTotalAttributeCount());
    }

    @Test
    void exceptionEventsKeepOnlyTheType() {
        EventData exception = EventData.create(3, "exception", Attributes.of(
                EXCEPTION_TYPE, "jakarta.ws.rs.NotFoundException",
                EXCEPTION_MESSAGE, "user jdoe@corp.example not found",
                EXCEPTION_STACKTRACE, "at org.keycloak..."));

        EventData out = exported(span(Attributes.empty(), List.of(exception)), false).getEvents().getFirst();

        assertEquals("exception", out.getName());
        assertEquals(Attributes.of(EXCEPTION_TYPE, "jakarta.ws.rs.NotFoundException"), out.getAttributes());
    }

    @Test
    void flushAndShutdownReachTheDelegate() {
        InMemorySpanExporter memory = InMemorySpanExporter.create();
        TelemetryRedaction.RedactingExporter exporter = new TelemetryRedaction.RedactingExporter(memory, false);
        exporter.export(List.of(span(Attributes.of(TOOL, "listRealms"), List.of())));

        assertTrue(exporter.flush().isSuccess());
        assertTrue(exporter.shutdown().isSuccess());
        // A shut-down in-memory exporter drops what it held
        assertEquals(List.of(), memory.getFinishedSpanItems());
    }

    @Test
    void spansWithoutSensitiveAttributesPassUnchanged() {
        Attributes attributes = Attributes.of(TOOL, "listRealms");

        assertEquals(attributes, exported(span(attributes, List.of()), false).getAttributes());
    }
}
