package io.github.strengthened.keycloakmcp.tools;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import io.github.strengthened.keycloakmcp.model.OrganizationDetail;
import io.github.strengthened.keycloakmcp.model.OrganizationSummary;
import io.github.strengthened.keycloakmcp.service.OrganizationService;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;

@Singleton
public class OrganizationTools {

    static final String ORGANIZATION_ARG = "Organization id, or its exact name";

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
}
