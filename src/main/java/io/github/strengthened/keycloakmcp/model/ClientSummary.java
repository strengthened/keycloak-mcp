package io.github.strengthened.keycloakmcp.model;

public record ClientSummary(
        String id,
        String clientId,
        String name,
        boolean enabled,
        String protocol,
        boolean publicClient,
        boolean serviceAccountsEnabled) {
}
