package io.github.strengthened.keycloakmcp.observability;

import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import jakarta.inject.Singleton;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdkBuilder;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.data.DelegatingSpanData;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import io.quarkus.opentelemetry.runtime.AutoConfiguredOpenTelemetrySdkBuilderCustomizer;

/**
 * Redacts every span before export: URLs lose the query string and, unless
 * {@code keycloak-mcp.tracing.keep-path-ids} is set, their path ids (through {@link AdminRoutes}); the MCP session id
 * and JSON-RPC error messages are dropped; exception events keep only the exception type. It wraps whichever exporter
 * the SDK builds, so OTLP and the test exporter see the same output.
 */
@Singleton
public class TelemetryRedaction implements AutoConfiguredOpenTelemetrySdkBuilderCustomizer {

    static final AttributeKey<String> URL_FULL = AttributeKey.stringKey("url.full");
    static final AttributeKey<String> URL_PATH = AttributeKey.stringKey("url.path");
    static final Set<String> DROPPED = Set.of("url.query", "mcp.session.id", "rpc.jsonrpc.error_message");
    static final Set<String> DROPPED_FROM_EVENTS = Set.of("exception.message", "exception.stacktrace");

    @ConfigProperty(name = "keycloak-mcp.tracing.keep-path-ids")
    boolean keepPathIds;

    // shortcut: AutoConfiguredOpenTelemetrySdkBuilderCustomizer sits in Quarkus' runtime package, not a documented API;
    // TracingTest fails if a Quarkus upgrade stops calling it, then move to a documented exporter hook
    @Override
    public void customize(AutoConfiguredOpenTelemetrySdkBuilder builder) {
        builder.addSpanExporterCustomizer((exporter, config) -> new RedactingExporter(exporter, keepPathIds));
    }

    record RedactingExporter(SpanExporter delegate, boolean keepPathIds) implements SpanExporter {

        @Override
        public CompletableResultCode export(Collection<SpanData> spans) {
            return delegate.export(spans.stream().<SpanData> map(span -> new Redacted(span, keepPathIds)).toList());
        }

        @Override
        public CompletableResultCode flush() {
            return delegate.flush();
        }

        @Override
        public CompletableResultCode shutdown() {
            return delegate.shutdown();
        }
    }

    static final class Redacted extends DelegatingSpanData {

        private final Attributes attributes;
        private final List<EventData> events;

        Redacted(SpanData span, boolean keepPathIds) {
            super(span);
            this.attributes = attributes(span.getAttributes(), keepPathIds);
            this.events = span.getEvents().stream().map(Redacted::event).toList();
        }

        @Override
        public Attributes getAttributes() {
            return attributes;
        }

        @Override
        public int getTotalAttributeCount() {
            return attributes.size();
        }

        @Override
        public List<EventData> getEvents() {
            return events;
        }

        static Attributes attributes(Attributes original, boolean keepPathIds) {
            AttributesBuilder builder = original.toBuilder().removeIf(key -> DROPPED.contains(key.getKey()));
            String url = original.get(URL_FULL);
            if (url != null) {
                builder.put(URL_FULL, url(url, keepPathIds));
            }
            String path = original.get(URL_PATH);
            if (path != null && !keepPathIds) {
                builder.put(URL_PATH, AdminRoutes.template(path));
            }
            return builder.build();
        }

        static String url(String url, boolean keepPathIds) {
            try {
                URI uri = URI.create(url);
                String path = keepPathIds ? uri.getRawPath() : AdminRoutes.template(uri.getRawPath());
                path = path == null || path.startsWith("/") ? path : "/" + path;
                String authority = uri.getRawAuthority() == null ? "" : "//" + uri.getRawAuthority();
                return uri.getScheme() + ":" + authority + path;
            } catch (IllegalArgumentException e) {
                return AdminRoutes.OTHER;
            }
        }

        static EventData event(EventData event) {
            Attributes kept = event.getAttributes().toBuilder()
                    .removeIf(key -> DROPPED_FROM_EVENTS.contains(key.getKey())).build();
            return kept.size() == event.getAttributes().size() ? event
                    : EventData.create(event.getEpochNanos(), event.getName(), kept);
        }
    }
}
