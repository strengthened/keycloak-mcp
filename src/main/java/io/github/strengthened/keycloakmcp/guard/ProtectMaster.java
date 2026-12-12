package io.github.strengthened.keycloakmcp.guard;

import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolInputGuardrail;

/**
 * Rejects a call whose {@code realm} argument is {@code master} in any case, ignoring surrounding whitespace. The
 * master realm holds the administrators of the whole Keycloak instance, so tools that change it stay out of reach of
 * MCP clients.
 */
public class ProtectMaster implements ToolInputGuardrail {

    @Override
    public void apply(ToolInputContext context) {
        // A database with a case-insensitive or space-padding collation finds master under MASTER or "master " too
        if (context.getArguments().getValue("realm") instanceof String realm
                && realm.strip().equalsIgnoreCase("master")) {
            throw new ToolCallException(context.getTool().name()
                    + " is refused for the master realm, which holds the Keycloak administrators. Nothing was changed.");
        }
    }
}
