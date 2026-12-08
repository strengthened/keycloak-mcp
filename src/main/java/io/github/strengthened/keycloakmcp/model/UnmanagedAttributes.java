package io.github.strengthened.keycloakmcp.model;

import org.keycloak.representations.userprofile.config.UPConfig.UnmanagedAttributePolicy;

/** What the user profile does with attributes it does not declare. Keycloak has no value for DISABLED. */
public enum UnmanagedAttributes {
    DISABLED(null),
    ENABLED(UnmanagedAttributePolicy.ENABLED),
    ADMIN_VIEW(UnmanagedAttributePolicy.ADMIN_VIEW),
    ADMIN_EDIT(UnmanagedAttributePolicy.ADMIN_EDIT);

    private final UnmanagedAttributePolicy keycloak;

    UnmanagedAttributes(UnmanagedAttributePolicy keycloak) {
        this.keycloak = keycloak;
    }

    public UnmanagedAttributePolicy keycloakValue() {
        return keycloak;
    }

    public static UnmanagedAttributes of(UnmanagedAttributePolicy policy) {
        return policy == null ? DISABLED : valueOf(policy.name());
    }
}
