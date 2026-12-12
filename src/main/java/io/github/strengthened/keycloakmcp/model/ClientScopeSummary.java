package io.github.strengthened.keycloakmcp.model;

/** {@code realmDefault} is what new clients of the realm get the scope as. */
public record ClientScopeSummary(
        String id,
        String name,
        String description,
        String protocol,
        ScopeType realmDefault) {
}
