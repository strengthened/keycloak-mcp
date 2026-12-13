package io.github.strengthened.keycloakmcp.tools;

import jakarta.inject.Singleton;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkiverse.mcp.server.FilterContext;
import io.quarkiverse.mcp.server.PromptFilter;
import io.quarkiverse.mcp.server.PromptManager.PromptInfo;
import io.quarkiverse.mcp.server.ToolFilter;
import io.quarkiverse.mcp.server.ToolManager.ToolAnnotations;
import io.quarkiverse.mcp.server.ToolManager.ToolInfo;

/**
 * Under {@code MCP_READ_ONLY=true}, hides every tool whose {@code readOnlyHint} is not true, and the
 * {@code setup-client} prompt that only creates things, from the lists and refuses them when called. A tool without
 * annotations counts as a write tool. The client secret switch still applies on top. quarkus-mcp-server treats a
 * filter that throws as passed, so this one only reads the hint and compares a name.
 */
@Singleton
class ReadOnlyFilter implements ToolFilter, PromptFilter {

    static final String SETUP_CLIENT_PROMPT = "setup-client";

    private final boolean readOnly;

    ReadOnlyFilter(@ConfigProperty(name = "keycloak-mcp.read-only") boolean readOnly) {
        this.readOnly = readOnly;
    }

    @Override
    public boolean test(ToolInfo tool, FilterContext context) {
        return !readOnly || tool.annotations().map(ToolAnnotations::readOnlyHint).orElse(false);
    }

    @Override
    public boolean test(PromptInfo prompt, FilterContext context) {
        return !readOnly || !SETUP_CLIENT_PROMPT.equals(prompt.name());
    }
}
