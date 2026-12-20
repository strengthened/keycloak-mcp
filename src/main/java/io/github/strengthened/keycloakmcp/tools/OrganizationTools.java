package io.github.strengthened.keycloakmcp.tools;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.guard.RequireConfirmFlag;
import io.github.strengthened.keycloakmcp.model.GroupSummary;
import io.github.strengthened.keycloakmcp.model.OrganizationDetail;
import io.github.strengthened.keycloakmcp.model.OrganizationGroupDetail;
import io.github.strengthened.keycloakmcp.model.OrganizationInput;
import io.github.strengthened.keycloakmcp.model.OrganizationInvitation;
import io.github.strengthened.keycloakmcp.model.OrganizationMember;
import io.github.strengthened.keycloakmcp.model.OrganizationSummary;
import io.github.strengthened.keycloakmcp.model.UserDetail;
import io.github.strengthened.keycloakmcp.service.OrganizationGroupService;
import io.github.strengthened.keycloakmcp.service.OrganizationService;
import io.github.strengthened.keycloakmcp.service.UserService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolGuardrails;

@Singleton
public class OrganizationTools {

    static final String ORGANIZATION_ARG = "Organization id, or its exact name";
    static final String MEMBERSHIP_TYPES = "MANAGED|UNMANAGED";
    /** Keycloak answers 500 for any other value, lower case included. */
    static final String INVITATION_STATUSES = "PENDING|EXPIRED";
    static final String INVITATION_ARG = "Invitation id, or the invited email address";
    static final String ATTRIBUTES_ARG = "Attributes, each a list of values, e.g. {\"tier\": [\"gold\"]}";
    static final String GROUP_PATH_ARG = "Organization group path, for example /eng/backend";
    static final String DOMAINS_ARG = "Email domains, each with name, verified, autoRedirect and the alias of a linked"
            + " identity provider to send its users to (identityProviderAlias), e.g. [{\"name\": \"acme.example\","
            + " \"verified\": true}]";

    @Inject
    Confirmation confirmation;

    @Inject
    OrganizationService organizations;

    @Inject
    OrganizationGroupService groups;

    @Inject
    UserService users;

    @Tool(title = "List organizations", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the organizations of a realm: id, name, alias, enabled and domain names. Returns at most `max` organizations starting at `first`. The realm must have organizations turned on.")
    List<OrganizationSummary> listOrganizations(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Substring matched against the name or a domain; empty lists all", defaultValue = "") String search,
            @ToolArg(description = "Number of results to skip, for paging", defaultValue = "0") @Min(0) int first,
            @ToolArg(description = "Max results (1-500)", defaultValue = "50") @Min(1) @Max(500) int max) {
        return organizations.list(realm, search, first, max);
    }

    @Tool(title = "Get organization", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Show an organization: name, alias, enabled, description, redirect URL, attributes, domains (verified, autoRedirect, and the identity provider the domain routes to), member count, and each linked identity provider with autoMembership and membershipType. MANAGED members are deleted when they leave the organization; UNMANAGED members only leave.")
    OrganizationDetail getOrganization(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization) {
        return organizations.get(realm, organization);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Create organization", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = false), description = "Create an organization in a realm. Name and alias must be unique; the alias defaults to the name and cannot change later. A domain can belong to one organization only. Returns the organization as getOrganization does. Refused for the master realm.")
    OrganizationDetail createOrganization(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Name, unique in the realm") @NotBlank String name,
            @ToolArg(description = "Alias, unique in the realm; default the name; cannot change later") Optional<String> alias,
            @ToolArg(description = "Description") Optional<String> description,
            @ToolArg(description = "URL users are sent to after signing in through the organization") Optional<String> redirectUrl,
            @ToolArg(description = "false to create the organization disabled; default true") Optional<Boolean> enabled,
            @ToolArg(description = ATTRIBUTES_ARG) Optional<Map<String, List<String>>> attributes,
            @ToolArg(description = DOMAINS_ARG) Optional<List<OrganizationDetail.Domain>> domains) {
        return organizations.create(realm, new OrganizationInput(name, alias.orElse(null), description.orElse(null),
                redirectUrl.orElse(null), enabled.orElse(null), attributes.orElse(null), domains.orElse(null)));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update organization", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Update an organization. Only the supplied fields change: supplied attributes replace those keys and keep the others, and a supplied domain list replaces every domain. The alias cannot change. Disabling an enabled organization makes Keycloak skip it at sign-in, leave it out of tokens and make its managed members read-only, so it "
            + Confirmation.ASKS_LOWER + " Returns the organization as getOrganization does. Refused for the master realm.")
    OrganizationDetail updateOrganization(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = "New name, unique in the realm") Optional<String> name,
            @ToolArg(description = "Description") Optional<String> description,
            @ToolArg(description = "URL users are sent to after signing in through the organization") Optional<String> redirectUrl,
            @ToolArg(description = "false to disable the organization (asks the user to confirm), true to enable it") Optional<Boolean> enabled,
            @ToolArg(description = "Attributes to set, each a list of values, e.g. {\"tier\": [\"gold\"]}") Optional<Map<String, List<String>>> attributes,
            @ToolArg(description = DOMAINS_ARG + "; replaces every domain") Optional<List<OrganizationDetail.Domain>> domains,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return organizations.update(realm, organization, new OrganizationInput(name.orElse(null), null,
                description.orElse(null), redirectUrl.orElse(null), enabled.orElse(null), attributes.orElse(null),
                domains.orElse(null)),
                label -> confirmation.require("updateOrganization", elicitation, confirm, "Disable " + label
                        + " in realm " + realm + "? Keycloak then skips it at sign-in, leaves it out of tokens and"
                        + " makes its managed members read-only.",
                        "Disabling " + label + " in realm " + realm + " makes Keycloak skip it at sign-in, leave it"
                                + " out of tokens and make its managed members read-only. Call again with"
                                + " confirm=true to proceed."));
    }

    @Tool(title = "List organization members", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the members of an organization: id, username, email, first and last name, enabled and membership type. MANAGED members came in through an identity provider linked as MANAGED and are deleted when they leave; UNMANAGED members only leave. Returns at most `max` members starting at `first`.")
    List<OrganizationMember> listOrganizationMembers(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = "Substring matched against username, email, first and last name", defaultValue = "") String search,
            @ToolArg(description = "MANAGED or UNMANAGED to list only those members") Optional<@Pattern(regexp = MEMBERSHIP_TYPES) String> membershipType,
            @ToolArg(description = "Number of results to skip, for paging", defaultValue = "0") @Min(0) int first,
            @ToolArg(description = "Max results (1-500)", defaultValue = "50") @Min(1) @Max(500) int max) {
        return organizations.members(realm, organization, search, membershipType.orElse(null), first, max);
    }

    @Tool(title = "Get user organizations", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the organizations a user belongs to, as listOrganizations shows them.")
    List<OrganizationSummary> getUserOrganizations(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId) {
        return organizations.userOrganizations(realm, userId);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Add organization member", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = false), description = "Add an existing user to an organization as an UNMANAGED member. The user's email need not match the organization's domains. Refused for the master realm.")
    String addOrganizationMember(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername) {
        String user = UserService.label(users.expect(realm, userId, expectedUsername), userId);
        return "Added " + user + " to " + organizations.addMember(realm, organization, userId) + " in realm " + realm;
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Remove organization member", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Remove a member from an organization. An UNMANAGED member only leaves; for a MANAGED member Keycloak deletes the user account. "
            + Confirmation.ASKS + " Refused for the master realm.")
    String removeOrganizationMember(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String username = users.expect(realm, userId, expectedUsername);
        String user = UserService.label(username, userId);
        String[] type = new String[1];
        String org = organizations.removeMember(realm, organization, userId, user, (label, membershipType) -> {
            type[0] = membershipType;
            confirmation.require("removeOrganizationMember", elicitation, confirm,
                    removalQuestion(user, username, label, realm, membershipType));
        });
        return "Removed " + user + " from " + org + " in realm " + realm
                + ("MANAGED".equals(type[0]) ? "; Keycloak deleted the user account" : "; the user account stays");
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Set organization membership type", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Set a member's membership type. Keycloak deletes the user account of a MANAGED member when the member is removed from the organization or the organization is deleted; an UNMANAGED member only leaves. Only one organization may manage a user. Making a member MANAGED "
            + Confirmation.ASKS_LOWER
            + " Returns the member as listOrganizationMembers shows it. Refused for the master realm.")
    OrganizationMember setOrganizationMembershipType(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = "MANAGED or UNMANAGED") @NotBlank @Pattern(regexp = MEMBERSHIP_TYPES) String membershipType,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String username = users.expect(realm, userId, expectedUsername);
        String user = UserService.label(username, userId);
        return organizations.setMembershipType(realm, organization, userId, user, membershipType,
                label -> confirmation.require("setOrganizationMembershipType", elicitation, confirm,
                        managedQuestion(user, username, label, realm),
                        "Making " + user + " a MANAGED member of " + label + " in realm " + realm + " means Keycloak"
                                + " deletes the user account when " + username + " is removed from the organization"
                                + " or the organization is deleted. Call again with confirm=true to proceed."));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Link organization identity provider", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Link an identity provider to an organization, or change the settings of an existing link. autoMembership: users who sign in through the provider join the organization. membershipType MANAGED: those members are deleted when they leave; it needs autoMembership and only one organization per provider may use it. A provider can link to several organizations. Returns the organization as getOrganization does. Refused for the master realm.")
    OrganizationDetail linkOrganizationIdentityProvider(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = "Identity provider alias") @NotBlank String alias,
            @ToolArg(description = "Whether users signing in through the provider join the organization; a new link defaults to true") Optional<Boolean> autoMembership,
            @ToolArg(description = "MANAGED or UNMANAGED; a new link defaults to UNMANAGED") Optional<@Pattern(regexp = MEMBERSHIP_TYPES) String> membershipType) {
        return organizations.link(realm, organization, alias, autoMembership.orElse(null),
                membershipType.orElse(null));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Unlink organization identity provider", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Unlink an identity provider from an organization. The provider stays in the realm, and the organization's domains stop routing to it. Refused for the master realm.")
    String unlinkOrganizationIdentityProvider(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = "Identity provider alias") @NotBlank String alias) {
        return "Unlinked identity provider " + alias + " from " + organizations.unlink(realm, organization, alias)
                + " in realm " + realm + "; the provider stays";
    }

    @Tool(title = "List organization invitations", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the invitations of an organization: id, email, first and last name, status (PENDING, or EXPIRED once expiresAt has passed), sentAt and expiresAt. An accepted or revoked invitation is gone. Returns at most `max` invitations starting at `first`.")
    List<OrganizationInvitation> listOrganizationInvitations(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = "PENDING or EXPIRED to list only those invitations") Optional<@Pattern(regexp = INVITATION_STATUSES) String> status,
            @ToolArg(description = "Exact email address; empty matches any", defaultValue = "") String email,
            @ToolArg(description = "Substring matched against email, first and last name; empty matches any", defaultValue = "") String search,
            @ToolArg(description = "Number of results to skip, for paging", defaultValue = "0") @Min(0) int first,
            @ToolArg(description = "Max results (1-500)", defaultValue = "50") @Min(1) @Max(500) int max) {
        return organizations.invitations(realm, organization, status.orElse(null), email, search, first, max);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Invite organization member", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = true), description = "Invite someone to an organization by email, or an existing user by id. Keycloak emails the address at once: a user with that email gets a link to join, anyone else a link to register and join. The link expires after the realm's admin action token lifespan (12 hours by default). Keycloak refuses an email that is already a member or has a pending invitation, and a disabled organization. Returns the invitation as listOrganizationInvitations shows it. Needs the realm's SMTP settings. Refused for the master realm.")
    OrganizationInvitation inviteOrganizationMember(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = "Email address to invite; give this or userId") Optional<String> email,
            @ToolArg(description = "Id (UUID) of an existing user to invite at their email; give this or email") Optional<String> userId,
            @ToolArg(description = UserService.EXPECTED_ARG + "; required with userId") Optional<String> expectedUsername,
            @ToolArg(description = "First name for the registration form; give it with lastName or not at all") Optional<String> firstName,
            @ToolArg(description = "Last name for the registration form; give it with firstName or not at all") Optional<String> lastName,
            @ToolArg(description = "Client id whose home URL the user lands on after joining; default the account client, which sends the user to the organization's redirect URL when set") Optional<String> clientId) {
        if (email.isPresent() == userId.isPresent()) {
            throw new ToolCallException("Give either email or userId, not both. Nothing was sent.");
        }
        if (firstName.isPresent() != lastName.isPresent()) {
            // Keycloak drops a first name sent without a last name, and the other way round
            throw new ToolCallException("Give both firstName and lastName, or neither. Nothing was sent.");
        }
        String address = email.orElse(null);
        if (userId.isPresent()) {
            String expected = expectedUsername
                    .orElseThrow(() -> new ToolCallException("Give expectedUsername with userId. Nothing was sent."));
            UserDetail user = users.get(realm, userId.get());
            UserService.requireExpected(realm, userId.get(), user.username(), expected);
            if (user.email() == null || user.email().isBlank()) {
                throw new ToolCallException("User " + user.username() + " (" + userId.get() + ") has no email"
                        + " address, so it cannot be invited. Nothing was sent.");
            }
            address = user.email();
        }
        return organizations.invite(realm, organization, address, firstName.orElse(null), lastName.orElse(null),
                clientId.orElse(null));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Resend organization invitation", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = true), description = "Resend an organization invitation, pending or expired. Keycloak emails the address at once and replaces the invitation with a new one: a new id and a new expiry, and the old id and link stop working. Keycloak refuses a disabled organization. Needs the realm's SMTP settings. Refused for the master realm.")
    String resendOrganizationInvitation(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = INVITATION_ARG) @NotBlank String invitation) {
        return organizations.resend(realm, organization, invitation);
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Revoke organization invitation", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Revoke an organization invitation: Keycloak deletes it and the emailed link stops working. Inviting the address again sends a new email. "
            + Confirmation.ASKS + " Refused for the master realm.")
    String revokeOrganizationInvitation(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = INVITATION_ARG) @NotBlank String invitation,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        OrganizationService.Revocation revocation = organizations.revocation(realm, organization, invitation);
        String target = "invitation for " + revocation.invitation().email() + " to "
                + revocation.organizationLabel() + " in realm " + realm;
        confirmation.require("revokeOrganizationInvitation", elicitation, confirm, "Revoke the "
                + revocation.invitation().status() + " " + target + "? The emailed link stops working; inviting the"
                + " address again sends a new email.");
        organizations.revoke(realm, revocation);
        return "Revoked the " + target + "; its link no longer works";
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Delete organization", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Delete an organization. UNMANAGED members stay users; Keycloak deletes the user accounts of MANAGED members. Linked identity providers are unlinked, not deleted. Irreversible. "
            + Confirmation.ASKS + " Refused for the master realm.")
    String deleteOrganization(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        OrganizationService.Deletion deletion = organizations.deletion(realm, organization);
        confirmation.require("deleteOrganization", elicitation, confirm,
                deletionQuestion(deletion.label(), realm, deletion.members(), deletion.managed()));
        organizations.delete(realm, deletion.id());
        return "Deleted " + deletion.label() + " in realm " + realm;
    }

    @Tool(title = "List organization groups", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List every group of an organization, subgroups included, each with its full path such as /eng/backend. Organization groups are separate from realm groups: the realm group tools do not see them.")
    List<GroupSummary> listOrganizationGroups(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization) {
        return groups.list(realm, organization);
    }

    @Tool(title = "Get organization group", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Get an organization group by path: id, name, path, description, subgroup count and attributes.")
    OrganizationGroupDetail getOrganizationGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = GROUP_PATH_ARG) @NotBlank String path) {
        return groups.get(realm, organization, path);
    }

    @Tool(title = "Get organization group members", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the direct members of an organization group, as listOrganizationMembers shows members. Returns at most `max` members starting at `first`.")
    List<OrganizationMember> getOrganizationGroupMembers(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = GROUP_PATH_ARG) @NotBlank String path,
            @ToolArg(description = "Number of results to skip, for paging", defaultValue = "0") @Min(0) int first,
            @ToolArg(description = "Max results (1-500)", defaultValue = "50") @Min(1) @Max(500) int max) {
        return groups.members(realm, organization, path, first, max);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Create organization group", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = false), description = "Create an organization group, top-level or under an existing group of the same organization. Returns the new group with its path. Refused for the master realm.")
    OrganizationGroupDetail createOrganizationGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = "Group name, unique among its siblings") @NotBlank String name,
            @ToolArg(description = "Path of the parent group, for example /eng; omit for a top-level group") Optional<String> parentPath) {
        return groups.create(realm, organization, name, parentPath.filter(p -> !p.isBlank()).orElse(null));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update organization group", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Rename an organization group or set its attributes. Supplied attribute keys replace those keys and keep the others; the description stays. Subgroups follow a rename. Returns the group under its new path. Refused for the master realm.")
    OrganizationGroupDetail updateOrganizationGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = GROUP_PATH_ARG) @NotBlank String path,
            @ToolArg(description = "New name, unique among its siblings") Optional<String> name,
            @ToolArg(description = ATTRIBUTES_ARG) Optional<Map<String, List<String>>> attributes) {
        return groups.update(realm, organization, path, name.orElse(null), attributes.orElse(null));
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Move organization group", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Move an organization group, with its subgroups and members, under another group of the same organization, or to the top level when parentPath is omitted. "
            + Confirmation.ASKS + " Returns the group under its new path. Refused for the master realm.")
    OrganizationGroupDetail moveOrganizationGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = GROUP_PATH_ARG) @NotBlank String path,
            @ToolArg(description = "Path of the new parent group, for example /eng; omit to move to the top level") Optional<String> parentPath,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String parent = parentPath.filter(p -> !p.isBlank()).orElse(null);
        return groups.move(realm, organization, path, parent, label -> confirmation.require("moveOrganizationGroup",
                elicitation, confirm, moveQuestion(path, parent, label, realm)));
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Delete organization group", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Delete an organization group and all its subgroups. The members stay users and organization members. Irreversible. "
            + Confirmation.ASKS + " Refused for the master realm.")
    String deleteOrganizationGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = GROUP_PATH_ARG) @NotBlank String path,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        OrganizationGroupService.Deletion deletion = groups.deletion(realm, organization, path);
        confirmation.require("deleteOrganizationGroup", elicitation, confirm,
                groupDeletionQuestion(path, deletion.label(), realm, deletion.subGroups(), deletion.members()));
        groups.delete(deletion);
        return "Deleted group " + path + " of " + deletion.label() + " in realm " + realm
                + " with its subgroups; its members stay users";
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Add organization group member", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Add a member of the organization to one of its groups. Users outside the organization are refused. Refused for the master realm.")
    String addOrganizationGroupMember(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = GROUP_PATH_ARG) @NotBlank String path,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername) {
        String user = UserService.label(users.expect(realm, userId, expectedUsername), userId);
        return "Added " + user + " to group " + path + " of " + groups.addMember(realm, organization, path, userId)
                + " in realm " + realm;
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Remove organization group member", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Remove a user from an organization group. The user stays a member of the organization. Refused for the master realm.")
    String removeOrganizationGroupMember(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = ORGANIZATION_ARG) @NotBlank String organization,
            @ToolArg(description = GROUP_PATH_ARG) @NotBlank String path,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername) {
        String username = users.expect(realm, userId, expectedUsername);
        String org = groups.removeMember(realm, organization, path, userId);
        return "Removed " + UserService.label(username, userId) + " from group " + path + " of " + org + " in realm "
                + realm + "; " + username + " stays an organization member";
    }

    static String moveQuestion(String path, String parentPath, String organization, String realm) {
        return "Move group " + path + " of " + organization + " in realm " + realm
                + (parentPath == null ? " to the top level" : " under " + parentPath)
                + "? Its subgroups and members move with it.";
    }

    static String groupDeletionQuestion(String path, String organization, String realm, long subGroups, int members) {
        String subs = subGroups == 0 ? "no subgroups"
                : (subGroups == 1 ? "1 subgroup" : subGroups + " subgroups") + ", deleted with it,";
        String people = members == 0 ? "no direct members"
                : members >= OrganizationGroupService.MEMBER_CAP
                        ? "more than " + (OrganizationGroupService.MEMBER_CAP - 1) + " direct members, who stay users"
                        : members == 1 ? "1 direct member, who stays a user"
                                : members + " direct members, who stay users";
        return "Delete group " + path + " of " + organization + " in realm " + realm + "? It has " + subs + " and "
                + people + ". Irreversible.";
    }

    static String deletionQuestion(String organization, String realm, long members, int managed) {
        String count = members == 1 ? "1 member" : members + " members";
        String fate = managed == 0
                ? count + ", none MANAGED, so every member stays a user."
                : count + "; Keycloak deletes the user accounts of the "
                        + (managed >= OrganizationService.MANAGED_CAP ? "more than " + (OrganizationService.MANAGED_CAP - 1)
                                : managed)
                        + " MANAGED ones, and the others stay users.";
        return "Delete " + organization + " in realm " + realm + "? It has " + fate
                + " Linked identity providers are unlinked, not deleted. Irreversible.";
    }

    static String managedQuestion(String user, String username, String organization, String realm) {
        return "Make " + user + " a MANAGED member of " + organization + " in realm " + realm + "? Keycloak then deletes"
                + " the user account when " + username + " is removed from the organization or the organization is"
                + " deleted.";
    }

    static String removalQuestion(String user, String username, String organization, String realm,
            String membershipType) {
        return "Remove " + user + " from " + organization + " in realm " + realm + "? " + username
                + ("MANAGED".equals(membershipType)
                        ? " is a MANAGED member, so Keycloak deletes the user account. Irreversible."
                        : " is an UNMANAGED member, so the user account stays.");
    }
}
