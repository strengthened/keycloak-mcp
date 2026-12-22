package io.github.strengthened.keycloakmcp.tools;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.guard.RequireConfirmFlag;
import io.github.strengthened.keycloakmcp.model.GroupSummary;
import io.github.strengthened.keycloakmcp.model.UserCount;
import io.github.strengthened.keycloakmcp.model.UserDetail;
import io.github.strengthened.keycloakmcp.model.UserFilter;
import io.github.strengthened.keycloakmcp.model.UserInput;
import io.github.strengthened.keycloakmcp.model.RoleMappings;
import io.github.strengthened.keycloakmcp.model.UserSummary;
import io.github.strengthened.keycloakmcp.service.UserService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

@Singleton
public class UserTools {

    @Inject
    UserService users;

    @Inject
    Confirmation confirmation;

    @Tool(title = "Search users", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Search users in a realm by a search string or by fields. Returns at most `max` users starting at `first`. No filter lists users. With a field, attribute or identity provider filter the result can include service accounts.")
    List<UserSummary> searchUsers(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Substring matched against username, email, first and last name. Use `j*` for prefix or `\"jdoe\"` for exact match. Cannot be combined with the field, attribute or identity provider filters", defaultValue = "") String search,
            @ToolArg(description = "Substring of the username") Optional<String> username,
            @ToolArg(description = "Substring of the email address") Optional<String> email,
            @ToolArg(description = "Substring of the first name") Optional<String> firstName,
            @ToolArg(description = "Substring of the last name") Optional<String> lastName,
            @ToolArg(description = "Whether username, email, first and last name (substring by default) and attributes (exact by default) must match the whole value") Optional<Boolean> exact,
            @ToolArg(description = "Only enabled (true) or disabled (false) users") Optional<Boolean> enabled,
            @ToolArg(description = "Only users whose email is verified (true) or not (false)") Optional<Boolean> emailVerified,
            @ToolArg(description = "Attribute values that must all match, e.g. {\"department\": \"finance\"}") Optional<Map<String, String>> attributes,
            @ToolArg(description = "Alias of an identity provider the user is linked to") Optional<String> idpAlias,
            @ToolArg(description = "The user's id at that identity provider") Optional<String> idpUserId,
            @ToolArg(description = "Created on or after this day, yyyy-MM-dd") Optional<String> createdAfter,
            @ToolArg(description = "Created on or before this day, yyyy-MM-dd") Optional<String> createdBefore,
            @ToolArg(description = "Number of results to skip, for paging", defaultValue = "0") @Min(0) int first,
            @ToolArg(description = "Max results (1-500)", defaultValue = "50") @Min(1) @Max(500) int max) {
        UserFilter filter = new UserFilter(search, username.orElse(null), email.orElse(null), firstName.orElse(null),
                lastName.orElse(null), exact.orElse(null), enabled.orElse(null), emailVerified.orElse(null),
                attributes.orElse(null), idpAlias.orElse(null), idpUserId.orElse(null), createdAfter.orElse(null),
                createdBefore.orElse(null));
        return users.search(realm, filter, first, max);
    }

    @Tool(title = "Count users", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Count the users of a realm that match the searchUsers filters; no filter counts all users. With a field, attribute or identity provider filter the count can include service accounts.")
    UserCount countUsers(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Substring matched against username, email, first and last name. Use `j*` for prefix or `\"jdoe\"` for exact match. Cannot be combined with the field, attribute or identity provider filters", defaultValue = "") String search,
            @ToolArg(description = "Substring of the username") Optional<String> username,
            @ToolArg(description = "Substring of the email address") Optional<String> email,
            @ToolArg(description = "Substring of the first name") Optional<String> firstName,
            @ToolArg(description = "Substring of the last name") Optional<String> lastName,
            @ToolArg(description = "Whether username, email, first and last name (substring by default) and attributes (exact by default) must match the whole value") Optional<Boolean> exact,
            @ToolArg(description = "Only enabled (true) or disabled (false) users") Optional<Boolean> enabled,
            @ToolArg(description = "Only users whose email is verified (true) or not (false)") Optional<Boolean> emailVerified,
            @ToolArg(description = "Attribute values that must all match, e.g. {\"department\": \"finance\"}") Optional<Map<String, String>> attributes,
            @ToolArg(description = "Alias of an identity provider the user is linked to") Optional<String> idpAlias,
            @ToolArg(description = "The user's id at that identity provider") Optional<String> idpUserId,
            @ToolArg(description = "Created on or after this day, yyyy-MM-dd") Optional<String> createdAfter,
            @ToolArg(description = "Created on or before this day, yyyy-MM-dd") Optional<String> createdBefore) {
        UserFilter filter = new UserFilter(search, username.orElse(null), email.orElse(null), firstName.orElse(null),
                lastName.orElse(null), exact.orElse(null), enabled.orElse(null), emailVerified.orElse(null),
                attributes.orElse(null), idpAlias.orElse(null), idpUserId.orElse(null), createdAfter.orElse(null),
                createdBefore.orElse(null));
        return users.count(realm, filter);
    }

    @Tool(title = "Get user", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Get a user's details, including attributes, enabled flag and required actions.")
    UserDetail getUser(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId) {
        return users.get(realm, userId);
    }

    @Tool(title = "Get user groups", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the groups a user belongs to directly, each with its full path such as /finance/payables.")
    List<GroupSummary> getUserGroups(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId) {
        return users.groups(realm, userId);
    }

    @Tool(title = "Get user roles", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the realm roles and client roles mapped directly to a user. Client roles are keyed by clientId.")
    RoleMappings getUserRoles(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId) {
        return users.roles(realm, userId);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Create user", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = false), description = "Create a user. The user is enabled unless enabled=false. Returns the created user. Refused for the master realm.")
    UserDetail createUser(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Username, unique in the realm") @NotBlank String username,
            @ToolArg(description = "Email address") Optional<@Email String> email,
            @ToolArg(description = "First name") Optional<String> firstName,
            @ToolArg(description = "Last name") Optional<String> lastName,
            @ToolArg(description = "Whether the user can log in; default true") Optional<Boolean> enabled,
            @ToolArg(description = "Custom attributes, each a list of values, e.g. {\"department\": [\"finance\"]}") Optional<Map<String, List<String>>> attributes,
            @ToolArg(description = "Whether the email address counts as verified; default false") Optional<Boolean> emailVerified,
            @ToolArg(description = "Required actions for the next login, e.g. [\"UPDATE_PASSWORD\"]; each enabled in the realm (listRequiredActions)") Optional<List<String>> requiredActions) {
        return users.create(realm, username,
                input(Optional.empty(), email, firstName, lastName, enabled, emailVerified, requiredActions,
                        attributes));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update user", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Update a user. Only the supplied fields change; supplied attributes replace those keys and keep the others, and an empty list removes the attribute. Refused for the master realm.")
    UserDetail updateUser(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = "Email address") Optional<@Email String> email,
            @ToolArg(description = "First name") Optional<String> firstName,
            @ToolArg(description = "Last name") Optional<String> lastName,
            @ToolArg(description = "Whether the user can log in") Optional<Boolean> enabled,
            @ToolArg(description = "Attributes to set, each a list of values, e.g. {\"department\": [\"finance\"]}") Optional<Map<String, List<String>>> attributes,
            @ToolArg(description = "New username; the realm must allow editing usernames") Optional<@Pattern(regexp = ".*\\S.*", message = "must not be blank") String> username,
            @ToolArg(description = "Whether the email address counts as verified") Optional<Boolean> emailVerified,
            @ToolArg(description = "Required actions for the next login; replaces the user's list, [] clears it (listRequiredActions)") Optional<List<String>> requiredActions) {
        users.expect(realm, userId, expectedUsername);
        return users.update(realm, userId,
                input(username, email, firstName, lastName, enabled, emailVerified, requiredActions, attributes));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Reset password", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = false, openWorldHint = false), description = "Set a user's password. Temporary by default, so the user must change it at next login. The password is never returned. Refused for the master realm.")
    String resetPassword(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = "New password") @NotBlank String password,
            @ToolArg(description = "Whether the user must change it at next login", defaultValue = "true") boolean temporary) {
        users.expect(realm, userId, expectedUsername);
        users.resetPassword(realm, userId, password, temporary);
        return "Password set for user " + userId + " in realm " + realm + (temporary ? "; change required at next login" : "");
    }

    private static UserInput input(Optional<String> username, Optional<String> email, Optional<String> firstName,
            Optional<String> lastName, Optional<Boolean> enabled, Optional<Boolean> emailVerified,
            Optional<List<String>> requiredActions, Optional<Map<String, List<String>>> attributes) {
        return new UserInput(username.orElse(null), email.orElse(null), firstName.orElse(null), lastName.orElse(null),
                enabled.orElse(null), emailVerified.orElse(null), requiredActions.orElse(null),
                attributes.orElse(null));
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Delete user", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Delete a user. Irreversible. "
            + Confirmation.ASKS + " Refused for the master realm.")
    String deleteUser(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String username = users.expect(realm, userId, expectedUsername);
        confirmation.require("deleteUser", elicitation, confirm,
                "Delete " + UserService.label(username, userId) + " in realm " + realm + "? Irreversible.");
        users.delete(realm, userId);
        return "Deleted user " + userId + " in realm " + realm;
    }
}
