package io.github.strengthened.keycloakmcp.tools;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.jwt.JsonWebToken;

import io.github.strengthened.keycloakmcp.audit.Outcome;
import io.quarkiverse.mcp.server.GlobalGuardrail;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolInputGuardrail;
import io.quarkus.security.identity.SecurityIdentity;

/**
 * Caps tool calls per user on the HTTP server with a token bucket keyed by the token's {@code sub}: each key holds up to
 * {@code calls} tokens, refilled at {@code calls}
 * per {@code period}, and a call takes one. A bucket is stored as the time it is full again (the generic cell rate
 * algorithm), so a refill needs no timer. Buckets that are full again are dropped at most once per period, which bounds
 * the map by the users active in one period. Over stdio, or with {@code calls} at 0, every call passes.
 * <p>
 * It runs after {@link ToolAudit} (priority 0), so a refused call is audited as {@code limited}, and before the
 * guardrails declared on a tool. The count lives in this replica only.
 */
@GlobalGuardrail
@Priority(-10)
@Singleton
public class ToolRateLimit implements ToolInputGuardrail {

    private final int calls;
    private final long interval;
    private final long burst;
    private final long period;
    private final LongSupplier clock;
    private final Map<String, Long> fullAt = new ConcurrentHashMap<>();
    private volatile long lastSweep;

    @Inject
    SecurityIdentity identity;

    @Inject
    ToolRateLimit(@ConfigProperty(name = "keycloak-mcp.rate-limit.calls") int calls,
            @ConfigProperty(name = "keycloak-mcp.rate-limit.period") Duration period,
            @ConfigProperty(name = "quarkus.mcp.server.stdio.enabled") boolean stdio) {
        this(calls, period, System::nanoTime, stdio);
    }

    ToolRateLimit(int calls, Duration period, LongSupplier clock) {
        this(calls, period, clock, false);
    }

    // The settings are checked in every mode, so a typo fails at once; stdio only turns the limit off
    private ToolRateLimit(int calls, Duration period, LongSupplier clock, boolean stdio) {
        if (calls < 0) {
            throw new IllegalStateException("MCP_RATE_LIMIT_CALLS must be 0 (off) or more, got " + calls);
        }
        if (period.isNegative() || period.isZero()) {
            throw new IllegalStateException("MCP_RATE_LIMIT_PERIOD must be positive, got " + period);
        }
        this.calls = stdio ? 0 : calls;
        this.period = period.toNanos();
        this.interval = this.calls == 0 ? 0 : Math.max(1, this.period / this.calls);
        this.burst = this.calls == 0 ? 0 : (this.calls - 1) * interval;
        this.clock = clock;
        this.lastSweep = clock.getAsLong();
    }

    @Override
    public void apply(ToolInputContext context) {
        if (calls == 0) {
            return;
        }
        String key = identity.getPrincipal() instanceof JsonWebToken jwt && jwt.getSubject() != null
                ? jwt.getSubject()
                : identity.getPrincipal().getName();
        long wait = acquire(key);
        if (wait > 0) {
            Outcome.LIMITED.mark();
            throw new ToolCallException("Too many tool calls: the limit is " + calls + " per "
                    + TimeUnit.NANOSECONDS.toSeconds(period) + " s for each user. Retry in " + wait
                    + " s. Nothing was changed.");
        }
    }

    /** Takes a token for {@code key}: returns 0 when the call may go on, else the seconds until the next token. */
    long acquire(String key) {
        if (calls == 0) {
            return 0;
        }
        long now = clock.getAsLong();
        if (now - lastSweep >= period) {
            lastSweep = now;
            fullAt.values().removeIf(at -> at - now <= 0);
        }
        long[] wait = { 0 };
        fullAt.compute(key, (k, at) -> {
            long start = at == null || at - now < 0 ? now : at;
            long ahead = start - now - burst;
            if (ahead > 0) {
                wait[0] = ahead;
                return at;
            }
            return start + interval;
        });
        return wait[0] == 0 ? 0 : (wait[0] + TimeUnit.SECONDS.toNanos(1) - 1) / TimeUnit.SECONDS.toNanos(1);
    }

    Set<String> keys() {
        return Set.copyOf(fullAt.keySet());
    }
}
