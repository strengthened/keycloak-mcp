package io.github.strengthened.keycloakmcp.tools;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.NotBlank;

import org.keycloak.representations.idm.RoleRepresentation;

import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.guard.RequireConfirmFlag;
import io.github.strengthened.keycloakmcp.model.RoleSummary;
import io.github.strengthened.keycloakmcp.model.UpdatedRole;
import io.github.strengthened.keycloakmcp.service.AdminGrants;
import io.github.strengthened.keycloakmcp.service.RoleService;
import io.github.strengthened.keycloakmcp.service.UserService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

@Singleton
public class ClientRoleTools {

    static final String CLIENT_ID = "Client id as shown in the admin console (not the internal UUID)";
    static final String BUILT_IN = " Refused for the clients Keycloak creates in every realm (realm-management, account,"
            + " broker, admin-cli) and for the master realm.";

    @Inject
    Confirmation confirmation;

    @Inject
    RoleService roles;

    @Inject
    AdminGrants adminGrants;

    @Inject
    UserService users;

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Create client role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = false), description = "Create a role of one client."
            + BUILT_IN)
    RoleSummary createClientRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = CLIENT_ID) @NotBlank String clientId,
            @ToolArg(description = "Role name, unique in the client") @NotBlank String name,
            @ToolArg(description = "What the role grants") Optional<String> description) {
        return roles.createClientRole(realm, clientId, name, description.orElse(null));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update client role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Rename a client role, change its description or set attributes; what is not supplied stays. Holders keep the role under its new name, but apps that check the old name stop matching."
            + BUILT_IN)
    UpdatedRole updateClientRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = CLIENT_ID) @NotBlank String clientId,
            @ToolArg(description = "Role name") @NotBlank String name,
            @ToolArg(description = "New name, unique in the client") Optional<String> newName,
            @ToolArg(description = "What the role grants") Optional<String> description,
            @ToolArg(description = RoleService.ATTRIBUTES_ARG) Optional<Map<String, List<String>>> attributes) {
        RoleService.checkWritableClient(clientId);
        return roles.update(realm, name, clientId, newName.filter(n -> !n.isBlank()).orElse(null),
                description.orElse(null), attributes.orElse(null));
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Delete client role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Delete a client role; every user and group loses it. Irreversible. "
            + Confirmation.ASKS + BUILT_IN)
    String deleteClientRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = CLIENT_ID) @NotBlank String clientId,
            @ToolArg(description = "Role name") @NotBlank String name,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        RoleService.checkWritableClient(clientId);
        roles.find(realm, name, clientId);
        confirmation.require("deleteClientRole", elicitation, confirm, "Delete role " + name + " of client " + clientId
                + " in realm " + realm + "? Every user and group loses it. Irreversible.");
        roles.deleteClientRole(realm, clientId, name);
        return "Deleted role " + name + " of client " + clientId + " in realm " + realm;
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Assign client role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Grant a role of a client to a user. When the role is or carries a role of the realm-management client (admin rights), directly or through composites, "
            + Confirmation.ASKS_LOWER + " Refused for the master realm.")
    String assignClientRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = CLIENT_ID) @NotBlank String clientId,
            @ToolArg(description = "Role name") @NotBlank String role,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String username = users.expect(realm, userId, expectedUsername);
        String label = RoleService.label(role, clientId);
        RoleRepresentation found = roles.find(realm, role, clientId);
        AdminGrants.Check check = adminGrants.ofRole(realm, found);
        if (check.needsConfirmation()) {
            confirmation.require("assignClientRole", elicitation, confirm, "Grant role " + label + " to "
                    + UserService.label(username, userId) + " in realm " + realm + "? " + check.consequence(),
                    "Granting role " + label + " in realm " + realm + " needs confirm=true. "
                            + check.consequence() + " Call again with confirm=true to proceed.");
        }
        roles.assignClientRole(realm, userId, clientId, found);
        return "Assigned role " + label + " to user " + userId + " in realm " + realm;
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Unassign client role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Remove a client role from a user. Roles inherited through groups or composites are not affected; a role the user does not hold directly is refused. Refused for the master realm.")
    String unassignClientRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = CLIENT_ID) @NotBlank String clientId,
            @ToolArg(description = "Role name") @NotBlank String role) {
        String username = users.expect(realm, userId, expectedUsername);
        roles.unassignClientRole(realm, userId, username, clientId, role);
        return "Removed role " + RoleService.label(role, clientId) + " from user " + userId + " in realm " + realm;
    }
}
