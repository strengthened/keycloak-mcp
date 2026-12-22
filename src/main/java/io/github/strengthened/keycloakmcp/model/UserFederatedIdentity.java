package io.github.strengthened.keycloakmcp.model;

/** A user's link to an account at an identity provider. */
public record UserFederatedIdentity(
        String identityProvider,
        String externalUserId,
        String externalUsername) {
}
