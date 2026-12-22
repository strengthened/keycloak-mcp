package io.github.strengthened.keycloakmcp.model;

/** What Keycloak reads from a certificate or key; a field the input does not give is null. */
public record IdentityProviderCertificate(
        String publicKey,
        String certificate,
        String kid) {
}
