package io.github.strengthened.keycloakmcp.tools;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import org.keycloak.representations.idm.RoleRepresentation;

import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.RequireConfirmFlag;
import io.github.strengthened.keycloakmcp.model.RoleDetail;
import io.github.strengthened.keycloakmcp.model.RoleSummary;
import io.github.strengthened.keycloakmcp.model.UpdatedRole;
import io.github.strengthened.keycloakmcp.service.AdminGrants;
import io.github.strengthened.keycloakmcp.service.UserService;
import io.github.strengthened.keycloakmcp.service.RoleService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

@Singleton
public class RoleTools {

    private static final String SEARCH_ARG = "Part of a role name or description, any case; `%` and `_` are wildcards";
    private static final String FIRST_ARG = "Number of roles to skip, for paging";
    private static final String MAX_ARG = "Max roles (1-500); omit for all";

    @Inject
    Confirmation confirmation;

    @Inject
    RoleService roles;

    @Inject
    AdminGrants adminGrants;

    @Inject
    UserService users;

    @Tool(title = "List realm roles", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the realm roles of a realm, including built-in ones such as offline_access. Every role unless `search`, `first` or `max` narrows the list.")
    List<RoleSummary> listRealmRoles(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = SEARCH_ARG) Optional<String> search,
            @ToolArg(description = FIRST_ARG, defaultValue = "0") @Min(0) int first,
            @ToolArg(description = MAX_ARG) Optional<@Min(1) @Max(500) Integer> max) {
        return roles.listRealmRoles(realm, search.filter(s -> !s.isBlank()).orElse(null), first, max.orElse(null));
    }

    @Tool(title = "List client roles", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the roles defined by one client. Every role unless `search`, `first` or `max` narrows the list.")
    List<RoleSummary> listClientRoles(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Client id as shown in the admin console (not the internal UUID)") @NotBlank String clientId,
            @ToolArg(description = SEARCH_ARG) Optional<String> search,
            @ToolArg(description = FIRST_ARG, defaultValue = "0") @Min(0) int first,
            @ToolArg(description = MAX_ARG) Optional<@Min(1) @Max(500) Integer> max) {
        return roles.listClientRoles(realm, clientId, search.filter(s -> !s.isBlank()).orElse(null), first,
                max.orElse(null));
    }

    @Tool(title = "Get role", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Get a realm role, or a client role when clientId is given: its attributes, the roles it contains if composite"
            + " (client roles with their clientId), and the users and groups that hold it directly, at most `max` of each"
            + " starting at `first`. Holders through groups or composite roles are not listed.")
    RoleDetail getRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Role name") @NotBlank String name,
            @ToolArg(description = "Client id as shown in the admin console, for a client role; omit for a realm role") Optional<String> clientId,
            @ToolArg(description = "Number of users and groups to skip, for paging", defaultValue = "0") @Min(0) int first,
            @ToolArg(description = "Max users and max groups (1-500)", defaultValue = "50") @Min(1) @Max(500) int max) {
        return roles.get(realm, clientId.filter(id -> !id.isBlank()).orElse(null), name, first, max);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Create realm role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = false), description = "Create a realm role. Refused for the master realm.")
    RoleSummary createRealmRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Role name, unique in the realm") @NotBlank String name,
            @ToolArg(description = "What the role grants") Optional<String> description) {
        return roles.createRealmRole(realm, name, description.orElse(null));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Assign realm role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Grant a realm role to a user. When the role"
            + " carries roles of the realm-management client (admin rights), directly or through composites, "
            + Confirmation.ASKS_LOWER + " Refused for the master realm.")
    String assignRealmRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = "Realm role name") @NotBlank String role,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String username = users.expect(realm, userId, expectedUsername);
        AdminGrants.Check check = adminGrants.ofRealmRole(realm, role);
        if (check.needsConfirmation()) {
            confirmation.require("assignRealmRole", elicitation, confirm, "Grant realm role " + role + " to "
                    + UserService.label(username, userId) + " in realm " + realm + "? " + check.consequence(),
                    "Granting realm role " + role + " in realm " + realm + " needs confirm=true. "
                            + check.consequence() + " Call again with confirm=true to proceed.");
        }
        roles.assignRealmRole(realm, userId, role);
        return "Assigned realm role " + role + " to user " + userId + " in realm " + realm;
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Unassign realm role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Remove a realm role from a user. Roles inherited through groups or composites are not affected. Refused for the master realm.")
    String unassignRealmRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = "Realm role name") @NotBlank String role) {
        users.expect(realm, userId, expectedUsername);
        roles.unassignRealmRole(realm, userId, role);
        return "Removed realm role " + role + " from user " + userId + " in realm " + realm;
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update realm role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Rename a realm role, change its description or set attributes; what is not supplied stays. Holders keep the role under its new name, but apps that check the old name stop matching. Renaming the built-in roles (default-roles-<realm>, offline_access, uma_authorization) is refused. Refused for the master realm.")
    UpdatedRole updateRealmRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Realm role name") @NotBlank String name,
            @ToolArg(description = "New name, unique in the realm") Optional<String> newName,
            @ToolArg(description = "What the role grants") Optional<String> description,
            @ToolArg(description = RoleService.ATTRIBUTES_ARG) Optional<Map<String, List<String>>> attributes) {
        return roles.update(realm, name, null, newName.filter(n -> !n.isBlank()).orElse(null), description.orElse(null),
                attributes.orElse(null));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Add composite role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Make a role contain another realm or client role, so every holder of the role gains it. A role already contained stays as it is. Adding a role to itself, or a role that already contains it, is refused. When the added role carries roles of the realm-management client (admin rights), directly or through composites, "
            + Confirmation.ASKS_LOWER + " Refused for the master realm.")
    String addCompositeRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Name of the role that gets the composite") @NotBlank String role,
            @ToolArg(description = "Client id of that role, for a client role; omit for a realm role") Optional<String> roleClientId,
            @ToolArg(description = "Name of the role to add") @NotBlank String composite,
            @ToolArg(description = "Client id of the role to add, for a client role; omit for a realm role") Optional<String> compositeClientId,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String owner = roleClientId.filter(id -> !id.isBlank()).orElse(null);
        String addedOwner = compositeClientId.filter(id -> !id.isBlank()).orElse(null);
        String label = RoleService.label(role, owner);
        String addedLabel = RoleService.label(composite, addedOwner);
        RoleRepresentation target = roles.find(realm, role, owner);
        RoleRepresentation added = roles.find(realm, composite, addedOwner);
        roles.checkComposite(realm, target, owner, added, addedOwner);
        AdminGrants.Check check = adminGrants.ofRole(realm, added);
        if (check.needsConfirmation()) {
            confirmation.require("addCompositeRole", elicitation, confirm,
                    "Add role " + addedLabel + " to role " + label + " in realm " + realm + "? Every holder of "
                            + label + " gains it. " + check.consequence(),
                    "Adding role " + addedLabel + " to role " + label + " in realm " + realm + " needs confirm=true. "
                            + check.consequence() + " Call again with confirm=true to proceed.");
        }
        roles.addComposite(realm, target, added);
        return "Role " + label + " now contains " + addedLabel + " in realm " + realm;
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Remove composite role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Remove a realm or client role from the roles a role contains; holders keep it only through other routes. A role that is not directly contained is refused. Refused for the master realm.")
    String removeCompositeRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Name of the role that loses the composite") @NotBlank String role,
            @ToolArg(description = "Client id of that role, for a client role; omit for a realm role") Optional<String> roleClientId,
            @ToolArg(description = "Name of the role to remove") @NotBlank String composite,
            @ToolArg(description = "Client id of the role to remove, for a client role; omit for a realm role") Optional<String> compositeClientId) {
        String owner = roleClientId.filter(id -> !id.isBlank()).orElse(null);
        String removedOwner = compositeClientId.filter(id -> !id.isBlank()).orElse(null);
        roles.removeComposite(realm, role, owner, composite, removedOwner);
        return "Role " + RoleService.label(role, owner) + " no longer contains " + RoleService.label(composite,
                removedOwner) + " in realm " + realm;
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Delete realm role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Delete a realm role; every user and group loses it. Irreversible. "
            + Confirmation.ASKS
            + " Refused for the master realm.")
    String deleteRealmRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Realm role name") @NotBlank String name,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        confirmation.require("deleteRealmRole", elicitation, confirm,
                "Delete realm role " + name + " in realm " + realm + "? Every user and group loses it. Irreversible.");
        roles.deleteRealmRole(realm, name);
        return "Deleted realm role " + name + " in realm " + realm;
    }
}
