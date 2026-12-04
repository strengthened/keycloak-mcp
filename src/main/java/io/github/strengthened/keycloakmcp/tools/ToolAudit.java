package io.github.strengthened.keycloakmcp.tools;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.jboss.logging.Logger;
import org.jboss.logging.MDC;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkiverse.mcp.server.GlobalGuardrail;
import io.quarkiverse.mcp.server.ToolInputGuardrail;
import io.quarkiverse.mcp.server.ToolOutputGuardrail;
import io.quarkus.security.identity.SecurityIdentity;

/**
 * Writes one audit line per tool call and counts it as {@code keycloak.mcp.tool.calls} by tool and outcome. The line
 * names the tool, the {@code realm} argument, the caller's token {@code sub}, the outcome, the duration and, for a
 * client that keeps a session, a hash of the MCP session id, never the other arguments or the result. It runs as a
 * global guardrail: the input side records the call, the output side writes the line. Calls on one connection share
 * the CDI request context, so the two sides meet in a map keyed by connection and request id.
 */
@GlobalGuardrail
@Singleton
public class ToolAudit implements ToolInputGuardrail, ToolOutputGuardrail {

    static final Logger LOG = Logger.getLogger("io.github.strengthened.keycloakmcp.audit");
    static final long MAX_AGE = TimeUnit.MINUTES.toNanos(10);
    static final int MAX_VALUE = 128;

    /** Which token claims name the caller: {@code sub} always, {@code preferred_username} as well when asked. */
    public enum CallerField {
        SUB,
        USERNAME
    }

    /** What the caller saw. */
    public enum Outcome {
        OK("ok"),
        TOOL_ERROR("tool_error"),
        DECLINED("declined"),
        LIMITED("limited");

        final String value;

        Outcome(String value) {
            this.value = value;
        }
    }

    record Key(String connection, Object request) {
    }

    record Entry(long start, String realm, String caller, String callerName, String session) {
    }

    record Caller(String sub, String name) {
    }

    @Inject
    SecurityIdentity identity;
    @Inject
    MeterRegistry registry;
    @ConfigProperty(name = "keycloak-mcp.audit.caller")
    CallerField callerField;
    // stdio has no signed-in user: the configured admin identity is the caller
    @ConfigProperty(name = "quarkus.keycloak.admin-client.username")
    Optional<String> adminUsername;
    @ConfigProperty(name = "quarkus.keycloak.admin-client.client-id")
    Optional<String> adminClientId;

    private final Map<Key, Entry> calls = new ConcurrentHashMap<>();

    // The tools are blocking, so the input side, the refusal and the output side of one call run on one worker thread
    private static final ThreadLocal<Outcome> MARKED = new ThreadLocal<>();

    /** Marks the current call as declined: the confirmation was refused, or {@code confirm=true} was missing. */
    public static void declined() {
        MARKED.set(Outcome.DECLINED);
    }

    /** Marks the current call as refused by the per-user rate limit. */
    static void limited() {
        MARKED.set(Outcome.LIMITED);
    }

    @Override
    public void apply(ToolInputContext context) {
        long now = System.nanoTime();
        MARKED.remove();
        sweep(calls, now);
        Object realm = context.getArguments().getValue("realm");
        Caller caller = caller();
        calls.put(new Key(context.getConnection().id(), context.getRequestId()), new Entry(now,
                realm instanceof String value ? value : null, caller.sub(), caller.name(),
                // a stateless request gets a fresh transient connection, so its hash would group nothing
                context.getConnection().isTransient() ? null : sessionHash(context.getConnection().id())));
    }

    @Override
    public void apply(ToolOutputContext context) {
        Entry entry = calls.remove(new Key(context.getConnection().id(), context.getRequestId()));
        Outcome marked = MARKED.get();
        MARKED.remove();
        if (entry == null) {
            return;
        }
        Outcome outcome = marked != null ? marked
                : context.getResponse().isError() ? Outcome.TOOL_ERROR : Outcome.OK;
        String tool = context.getTool().name();
        Line line = new Line(tool, entry.realm(), entry.caller(), entry.callerName(), outcome,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - entry.start()), entry.session());
        Counter.builder("keycloak.mcp.tool.calls").tag("tool", tool).tag("outcome", outcome.value)
                .register(registry).increment();
        line.mdc().forEach(MDC::put);
        try {
            LOG.info(line.text());
        } finally {
            line.mdc().keySet().forEach(MDC::remove);
        }
    }

    /** The token's {@code sub} and, when asked and present, its {@code preferred_username}. */
    private Caller caller() {
        if (identity.getPrincipal() instanceof JsonWebToken jwt) {
            String name = callerField == CallerField.USERNAME ? jwt.getClaim("preferred_username") : null;
            return new Caller(jwt.getSubject(), name);
        }
        return new Caller(adminUsername.filter(u -> !u.isBlank()).orElse(adminClientId.orElse(null)), null);
    }

    /** Drops calls whose output side never ran (only a bug skips it), so the map stays small. */
    static <K> void sweep(Map<K, Entry> calls, long now) {
        calls.values().removeIf(entry -> now - entry.start() > MAX_AGE);
    }

    /** The first 16 hex characters of the SHA-256 of the session id: groups one session's calls, can't be reused. */
    static String sessionHash(String sessionId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sessionId.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** One audit line: a {@code key="value"} text and the same fields for the JSON formatter's MDC. */
    record Line(String tool, String realm, String caller, String callerName, Outcome outcome, long durationMs,
            String session) {

        Map<String, String> mdc() {
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("tool", tool);
            if (realm != null) {
                fields.put("realm", cut(realm));
            }
            fields.put("caller", caller == null ? "" : caller);
            if (callerName != null) {
                fields.put("callerName", cut(callerName));
            }
            fields.put("outcome", outcome.value);
            fields.put("durationMs", Long.toString(durationMs));
            if (session != null) {
                fields.put("session", session);
            }
            return fields;
        }

        String text() {
            StringBuilder text = new StringBuilder();
            mdc().forEach((key, value) -> text.append(text.isEmpty() ? "" : " ").append(key).append('=')
                    .append("durationMs".equals(key) ? value : quote(value)));
            return text.toString();
        }

        private static String cut(String value) {
            return value.length() > MAX_VALUE ? value.substring(0, MAX_VALUE) : value;
        }

        /** Quotes a value and escapes quotes, backslashes and control characters, so it can't end the line. */
        private static String quote(String value) {
            StringBuilder quoted = new StringBuilder("\"");
            for (char c : value.toCharArray()) {
                switch (c) {
                    case '"' -> quoted.append("\\\"");
                    case '\\' -> quoted.append("\\\\");
                    case '\n' -> quoted.append("\\n");
                    case '\r' -> quoted.append("\\r");
                    case '\t' -> quoted.append("\\t");
                    default -> {
                        if (Character.isISOControl(c)) {
                            quoted.append(String.format("\\u%04x", (int) c));
                        } else {
                            quoted.append(c);
                        }
                    }
                }
            }
            return quoted.append('"').toString();
        }
    }
}
