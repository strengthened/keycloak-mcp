package io.github.strengthened.keycloakmcp.tools;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/** Limits each user to 2 tool calls per hour, so a test can reach the limit without waiting for a refill. */
public class RateLimitProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of("MCP_RATE_LIMIT_CALLS", "2", "MCP_RATE_LIMIT_PERIOD", "1h");
    }
}
