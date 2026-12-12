package io.github.strengthened.keycloakmcp.service;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.UserResource;
import org.keycloak.representations.idm.CredentialRepresentation;

import io.github.strengthened.keycloakmcp.model.UserCredential;
import io.quarkiverse.mcp.server.ToolCallException;

/** A user's credentials, action emails and brute-force lockouts: the helpdesk side of a user. */
@Singleton
public class UserHelpdeskService {

    @Inject
    @Caller
    Keycloak keycloak;

    public List<UserCredential> credentials(String realm, String userId) {
        return KeycloakErrors.call(() -> user(realm, userId).credentials().stream()
                .map(UserHelpdeskService::credential)
                .toList());
    }

    /** The credential with this id, or a refusal that names the user. */
    public UserCredential credential(String realm, String userId, String username, String credentialId) {
        return credentials(realm, userId).stream()
                .filter(credential -> credential.id().equals(credentialId))
                .findFirst()
                .orElseThrow(() -> new ToolCallException("Credential " + credentialId + " not found for user "
                        + username + " in realm " + realm + ". Nothing was changed."));
    }

    public void deleteCredential(String realm, String userId, String credentialId) {
        KeycloakErrors.run(() -> user(realm, userId).removeCredential(credentialId));
    }

    private UserResource user(String realm, String userId) {
        return keycloak.realm(realm).users().get(userId);
    }

    /** Drops {@code credentialData} and {@code secretData}: hashing and OTP settings help no helpdesk task. */
    static UserCredential credential(CredentialRepresentation credential) {
        return new UserCredential(credential.getId(), credential.getType(), credential.getUserLabel(),
                credential.getCreatedDate());
    }
}
