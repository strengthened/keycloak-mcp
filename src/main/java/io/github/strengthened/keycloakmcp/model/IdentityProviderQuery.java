package io.github.strengthened.keycloakmcp.model;

/** Identity provider list filters and paging; a null field is not sent, and Keycloak then applies its default. */
public record IdentityProviderQuery(
        String search,
        ProviderTypeFilter type,
        ProviderCapability capability,
        Boolean realmOnly,
        Integer first,
        Integer max) {
}
