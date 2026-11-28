package io.github.strengthened.keycloakmcp.model;

public record IdentityProviderSummary(
        String alias,
        String displayName,
        String providerId,
        boolean enabled) {
}
