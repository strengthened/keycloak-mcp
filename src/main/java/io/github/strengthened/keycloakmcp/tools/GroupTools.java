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
import io.github.strengthened.keycloakmcp.model.GroupDetail;
import io.github.strengthened.keycloakmcp.model.GroupSummary;
import io.github.strengthened.keycloakmcp.model.UserSummary;
import io.github.strengthened.keycloakmcp.service.AdminGrants;
import io.github.strengthened.keycloakmcp.service.UserService;
import io.github.strengthened.keycloakmcp.service.GroupService;
import io.github.strengthened.keycloakmcp.service.RoleService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

@Singleton
public class GroupTools {

    @Inject
    Confirmation confirmation;

    @Inject
    GroupService groups;

    @Inject
    AdminGrants adminGrants;

    @Inject
    UserService users;

    @Inject
    RoleService roles;

    @Tool(title = "List groups", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List every group in a realm, subgroups included, each with its full path such as /finance/payables.")
    List<GroupSummary> listGroups(@ToolArg(description = "Realm name") @NotBlank String realm) {
        return groups.list(realm);
    }

    @Tool(title = "Get group", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Get a group by path: attributes, subgroup count and the realm and client roles mapped to it.")
    GroupDetail getGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Group path, for example /finance/payables") @NotBlank String path) {
        return groups.get(realm, path);
    }

    @Tool(title = "Get group members", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the users who are direct members of a group. Returns at most `max` users starting at `first`.")
    List<UserSummary> getGroupMembers(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Group path, for example /finance/payables") @NotBlank String path,
            @ToolArg(description = "Number of results to skip, for paging", defaultValue = "0") @Min(0) int first,
            @ToolArg(description = "Max results (1-500)", defaultValue = "50") @Min(1) @Max(500) int max) {
        return groups.members(realm, path, first, max);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Create group", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = false), description = "Create a group, top-level or under an existing parent. Returns the new group with its path. Refused for the master realm.")
    GroupDetail createGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Group name, unique among its siblings") @NotBlank String name,
            @ToolArg(description = "Path of the parent group, for example /finance; omit for a top-level group") Optional<String> parentPath) {
        return groups.create(realm, name, parentPath.orElse(null));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update group", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Rename a group or set its attributes. Supplied attribute keys replace those keys and keep the others. Subgroups follow a rename. Returns the group under its new path. Refused for the master realm.")
    GroupDetail updateGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Group path, for example /finance") @NotBlank String path,
            @ToolArg(description = "New name, unique among its siblings") Optional<String> name,
            @ToolArg(description = "Attributes to set, each a list of values, e.g. {\"cost-center\": [\"FIN-01\"]}") Optional<Map<String, List<String>>> attributes) {
        return groups.update(realm, path, name.orElse(null), attributes.orElse(null));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Move group", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Move a group, with its subgroups and members, under another group, or to the top level when parentPath is omitted. Members gain the roles of the new parent groups and lose those of the old ones. When the new parent or its parents map roles of the realm-management client (admin rights), "
            + Confirmation.ASKS_LOWER + " Returns the group under its new path. Refused for the master realm.")
    GroupDetail moveGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Group path, for example /payables") @NotBlank String path,
            @ToolArg(description = "Path of the new parent group, for example /finance; omit to move to the top level") Optional<String> parentPath,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String parent = parentPath.filter(p -> !p.isBlank()).orElse(null);
        GroupService.checkMove(path, parent);
        if (parent != null) {
            AdminGrants.Check check = adminGrants.ofGroup(realm, parent);
            if (check.needsConfirmation()) {
                confirmation.require("moveGroup", elicitation, confirm,
                        "Move group " + path + " under " + parent + " in realm " + realm
                                + "? Its members gain the roles of " + parent + ". " + check.consequence(),
                        "Moving group " + path + " under " + parent + " in realm " + realm + " needs confirm=true. "
                                + check.consequence() + " Call again with confirm=true to proceed.");
            }
        }
        return groups.move(realm, path, parent);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Assign group role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Map a realm role, or a role of a client, to a group; every member and every member of its subgroups gains it. A role already mapped stays as it is. When the role carries roles of the realm-management client (admin rights), directly or through composites, "
            + Confirmation.ASKS_LOWER + " Returns the group. Refused for the master realm.")
    GroupDetail assignGroupRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Group path, for example /support") @NotBlank String path,
            @ToolArg(description = "Role name") @NotBlank String role,
            @ToolArg(description = ClientMapperTools.ROLE_CLIENT_ID) Optional<String> roleClientId,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String owner = roleClientId.filter(id -> !id.isBlank()).orElse(null);
        String label = RoleService.label(role, owner);
        groups.get(realm, path);
        RoleRepresentation found = roles.find(realm, role, owner);
        AdminGrants.Check check = adminGrants.ofRole(realm, found);
        if (check.needsConfirmation()) {
            confirmation.require("assignGroupRole", elicitation, confirm,
                    "Map role " + label + " to group " + path + " in realm " + realm
                            + "? Every member gains it. " + check.consequence(),
                    "Mapping role " + label + " to group " + path + " in realm " + realm + " needs confirm=true. "
                            + check.consequence() + " Call again with confirm=true to proceed.");
        }
        return groups.assignRole(realm, path, found, owner);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Unassign group role", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Remove a realm role, or a role of a client, from a group's role mappings; members keep it only through other groups, composites or their own mappings. A role that is not mapped to the group is refused. Returns the group. Refused for the master realm.")
    GroupDetail unassignGroupRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Group path, for example /support") @NotBlank String path,
            @ToolArg(description = "Role name") @NotBlank String role,
            @ToolArg(description = ClientMapperTools.ROLE_CLIENT_ID) Optional<String> roleClientId) {
        return groups.unassignRole(realm, path, role, roleClientId.filter(id -> !id.isBlank()).orElse(null));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Add user to group", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Add a user to a group. When the group or a"
            + " parent group maps roles of the realm-management client (admin rights), directly or through composites, "
            + Confirmation.ASKS_LOWER + " Refused for the master realm.")
    String addUserToGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = "Group path, for example /finance") @NotBlank String path,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String username = users.expect(realm, userId, expectedUsername);
        AdminGrants.Check check = adminGrants.ofGroup(realm, path);
        if (check.needsConfirmation()) {
            confirmation.require("addUserToGroup", elicitation, confirm,
                    "Add " + UserService.label(username, userId) + " to group " + path
                            + " in realm " + realm + "? " + check.consequence(),
                    "Adding a user to group " + path + " in realm " + realm + " needs confirm=true. "
                            + check.consequence() + " Call again with confirm=true to proceed.");
        }
        groups.addMember(realm, userId, path);
        return "Added user " + userId + " to group " + path + " in realm " + realm;
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Remove user from group", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Remove a user from a group. Refused for the master realm.")
    String removeUserFromGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = "Group path, for example /finance") @NotBlank String path) {
        users.expect(realm, userId, expectedUsername);
        groups.removeMember(realm, userId, path);
        return "Removed user " + userId + " from group " + path + " in realm " + realm;
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Delete group", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Delete a group and all its subgroups; members lose the roles it granted. Irreversible. "
            + Confirmation.ASKS + " Refused for the master realm.")
    String deleteGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Group path, for example /finance/payables") @NotBlank String path,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        confirmation.require("deleteGroup", elicitation, confirm,
                "Delete group " + path + " and all its subgroups in realm " + realm + "? Irreversible.");
        groups.delete(realm, path);
        return "Deleted group " + path + " in realm " + realm;
    }
}
