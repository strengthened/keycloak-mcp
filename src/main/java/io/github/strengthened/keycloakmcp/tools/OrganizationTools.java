package io.github.strengthened.keycloakmcp.tools;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.model.OrganizationDetail;
import io.github.strengthened.keycloakmcp.model.OrganizationInput;
import io.github.strengthened.keycloakmcp.model.OrganizationSummary;
import io.github.strengthened.keycloakmcp.service.OrganizationService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

@Singleton
public class OrganizationTools {

    static final String ORGANIZATION_ARG = "Organization id, or its exact name";
    static final String ATTRIBUTES_ARG = "Attributes, each a list of values, e.g. {\"tier\": [\"gold\"]}";
    static final String DOMAINS_ARG = "Email domains, each with name, verified, autoRedirect and the alias of a linked"
            + " identity provider to send its users to (identityProviderAlias), e.g. [{\"name\": \"acme.example\","
            + " \"verified\": true}]";

    @Inject
    Confirmation confirmation;

    @Inject
    OrganizationService organizations;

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
}
