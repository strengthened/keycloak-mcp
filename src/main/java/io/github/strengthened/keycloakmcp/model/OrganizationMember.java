package io.github.strengthened.keycloakmcp.model;

/** {@code membershipType} is {@code MANAGED} (deleted when removed) or {@code UNMANAGED} (only leaves). */
public record OrganizationMember(
        String id,
        String username,
        String email,
        String firstName,
        String lastName,
        boolean enabled,
        String membershipType) {
}
