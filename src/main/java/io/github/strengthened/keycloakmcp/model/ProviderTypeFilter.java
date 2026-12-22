package io.github.strengthened.keycloakmcp.model;

/** The identity provider list filter {@code type}, as Keycloak's {@code IdentityProviderType}. */
public enum ProviderTypeFilter {
    ANY,
    USER_AUTHENTICATION,
    CLIENT_ASSERTION,
    TRUST_MATERIAL,
    EXCHANGE_EXTERNAL_TOKEN,
    JWT_AUTHORIZATION_GRANT
}
