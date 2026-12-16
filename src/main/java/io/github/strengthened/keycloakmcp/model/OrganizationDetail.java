package io.github.strengthened.keycloakmcp.model;

import java.util.List;
import java.util.Map;

/**
 * {@code identityProviders} are the providers linked to this organization, with the link's own settings.
 */
public record OrganizationDetail(
        String id,
        String name,
        String alias,
        boolean enabled,
        String description,
        String redirectUrl,
        Map<String, List<String>> attributes,
        List<Domain> domains,
        long memberCount,
        List<IdentityProviderLink> identityProviders) {

    /** {@code identityProviderAlias} is the provider users of this domain are sent to, or null. */
    public record Domain(String name, boolean verified, boolean autoRedirect, String identityProviderAlias) {
    }

    /**
     * {@code autoMembership}: users signing in through the provider join the organization. {@code membershipType}:
     * {@code MANAGED} members are deleted with their membership, {@code UNMANAGED} ones only leave.
     */
    public record IdentityProviderLink(String alias, boolean enabled, boolean autoMembership, String membershipType) {
    }
}
