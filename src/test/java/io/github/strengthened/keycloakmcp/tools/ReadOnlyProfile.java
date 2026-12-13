package io.github.strengthened.keycloakmcp.tools;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Turns read-only mode on with {@code MCP_READ_ONLY=true}, and the client secret tools on, to show that the two switches
 * combine.
 */
public class ReadOnlyProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of("MCP_READ_ONLY", "true", "MCP_CLIENT_SECRETS_ENABLED", "true");
    }
}
