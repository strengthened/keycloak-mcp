package io.github.strengthened.keycloakmcp.tools;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.NotBlank;

import io.github.strengthened.keycloakmcp.model.EffectiveRoles;
import io.github.strengthened.keycloakmcp.service.EffectiveRoleService;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;

@Singleton
public class EffectiveRoleTools {

    private static final String SOURCES = " Each role says whether it is mapped directly, which groups map it and which"
            + " roles contain it. A token can carry fewer roles (client scopes) or more (mappers). Without view-clients of"
            + " realm-management, client roles can be missing with no error.";

    @Inject
    EffectiveRoleService effectiveRoles;

    @Tool(title = "Get a user's effective roles", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List every realm and client role a user really has: mapped directly, through groups and parent groups, and through composite roles."
            + SOURCES)
    EffectiveRoles getUserEffectiveRoles(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId) {
        return effectiveRoles.ofUser(realm, userId);
    }

    @Tool(title = "Get a group's effective roles", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List every realm and client role the members of a group get from it: mapped to the group, to its parent groups, and through composite roles."
            + SOURCES)
    EffectiveRoles getGroupEffectiveRoles(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Group path, for example /finance/payables") @NotBlank String path) {
        return effectiveRoles.ofGroup(realm, path);
    }
}
