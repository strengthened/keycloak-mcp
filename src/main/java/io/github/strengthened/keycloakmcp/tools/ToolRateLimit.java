package io.github.strengthened.keycloakmcp.tools;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Caps tool calls per user with a token bucket: each key holds up to {@code calls} tokens, refilled at {@code calls}
 * per {@code period}, and a call takes one. A bucket is stored as the time it is full again (the generic cell rate
 * algorithm), so a refill needs no timer. Buckets that are full again are dropped at most once per period, which bounds
 * the map by the users active in one period.
 */
class ToolRateLimit {

    private final int calls;
    private final long interval;
    private final long burst;
    private final long period;
    private final LongSupplier clock;
    private final Map<String, Long> fullAt = new ConcurrentHashMap<>();
    private volatile long lastSweep;

    ToolRateLimit(int calls, Duration period, LongSupplier clock) {
        if (calls < 0) {
            throw new IllegalStateException("MCP_RATE_LIMIT_CALLS must be 0 (off) or more, got " + calls);
        }
        if (period.isNegative() || period.isZero()) {
            throw new IllegalStateException("MCP_RATE_LIMIT_PERIOD must be positive, got " + period);
        }
        this.calls = calls;
        this.period = period.toNanos();
        this.interval = calls == 0 ? 0 : Math.max(1, this.period / calls);
        this.burst = calls == 0 ? 0 : (calls - 1) * interval;
        this.clock = clock;
        this.lastSweep = clock.getAsLong();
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
