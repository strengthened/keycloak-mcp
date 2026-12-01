package io.github.strengthened.keycloakmcp.docs;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/** Turns the docs surfaces off with {@code MCP_DOCS_ENABLED=false}. */
public class DocsDisabledProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of("MCP_DOCS_ENABLED", "false");
    }
}
