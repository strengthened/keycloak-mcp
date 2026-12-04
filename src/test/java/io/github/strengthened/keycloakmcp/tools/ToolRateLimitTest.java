package io.github.strengthened.keycloakmcp.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class ToolRateLimitTest {

    private long now = TimeUnit.HOURS.toNanos(5);

    private ToolRateLimit limit(int calls, Duration period) {
        return new ToolRateLimit(calls, period, () -> now);
    }

    @Test
    void burstPassesThenRefusesWithWaitRoundedUp() {
        // 3 calls per 10 s: one token every 3.33 s
        ToolRateLimit limit = limit(3, Duration.ofSeconds(10));
        assertEquals(0, limit.acquire("alice"));
        assertEquals(0, limit.acquire("alice"));
        assertEquals(0, limit.acquire("alice"));
        assertEquals(4, limit.acquire("alice"));
        now += TimeUnit.SECONDS.toNanos(1);
        assertEquals(3, limit.acquire("alice"));
    }

    @Test
    void passesAfterTheWait() {
        ToolRateLimit limit = limit(2, Duration.ofMinutes(1));
        assertEquals(0, limit.acquire("alice"));
        assertEquals(0, limit.acquire("alice"));
        assertEquals(30, limit.acquire("alice"));
        now += TimeUnit.SECONDS.toNanos(30) - 1;
        assertEquals(1, limit.acquire("alice"));
        now += 1;
        assertEquals(0, limit.acquire("alice"));
        assertEquals(30, limit.acquire("alice"));
    }

    @Test
    void usersHaveTheirOwnBudget() {
        ToolRateLimit limit = limit(1, Duration.ofMinutes(1));
        assertEquals(0, limit.acquire("alice"));
        assertEquals(60, limit.acquire("alice"));
        assertEquals(0, limit.acquire("bob"));
    }

    @Test
    void sweepDropsOnlyFullBucketsOncePerPeriod() {
        // 2 calls per 60 s: one token every 30 s
        ToolRateLimit limit = limit(2, Duration.ofSeconds(60));
        assertEquals(0, limit.acquire("alice"));
        assertEquals(0, limit.acquire("bob"));
        assertEquals(0, limit.acquire("bob"));
        now += TimeUnit.SECONDS.toNanos(30);
        // alice is full again, but a period has not passed since the last sweep
        assertEquals(0, limit.acquire("bob"));
        assertEquals(Set.of("alice", "bob"), limit.keys());
        now += TimeUnit.SECONDS.toNanos(30);
        // bob is still one token short
        assertEquals(0, limit.acquire("carol"));
        assertEquals(Set.of("bob", "carol"), limit.keys());
    }

    @Test
    void zeroCallsTurnsTheLimitOff() {
        ToolRateLimit limit = limit(0, Duration.ofMinutes(1));
        for (int i = 0; i < 1000; i++) {
            assertEquals(0, limit.acquire("alice"));
        }
        assertEquals(Set.of(), limit.keys());
    }

    @Test
    void stdioLetsEveryCallPass() {
        ToolRateLimit limit = new ToolRateLimit(1, Duration.ofMinutes(1), true);
        assertEquals(0, limit.acquire("alice"));
        assertEquals(0, limit.acquire("alice"));
    }

    @Test
    void negativeCallsAreRefusedOverStdioToo() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> new ToolRateLimit(-1, Duration.ofMinutes(1), true));
        assertTrue(error.getMessage().startsWith("MCP_RATE_LIMIT_CALLS"), error.getMessage());
    }

    @Test
    void negativeCallsAreRefused() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> limit(-1, Duration.ofMinutes(1)));
        assertTrue(error.getMessage().startsWith("MCP_RATE_LIMIT_CALLS"), error.getMessage());
    }

    @Test
    void zeroPeriodIsRefused() {
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> limit(5, Duration.ZERO));
        assertTrue(error.getMessage().startsWith("MCP_RATE_LIMIT_PERIOD"), error.getMessage());
    }

    @Test
    void negativePeriodIsRefused() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> limit(5, Duration.ofSeconds(-1)));
        assertTrue(error.getMessage().startsWith("MCP_RATE_LIMIT_PERIOD"), error.getMessage());
    }
}
