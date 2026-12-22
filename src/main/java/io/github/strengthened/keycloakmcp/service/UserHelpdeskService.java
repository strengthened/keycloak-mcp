package io.github.strengthened.keycloakmcp.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.UserResource;
import org.keycloak.representations.idm.CredentialRepresentation;

import io.github.strengthened.keycloakmcp.model.RequiredActionSummary;
import io.github.strengthened.keycloakmcp.model.UserCredential;
import io.github.strengthened.keycloakmcp.model.UserDetail;
import io.github.strengthened.keycloakmcp.model.UserLockout;
import io.quarkiverse.mcp.server.ToolCallException;

/** A user's credentials, action emails and brute-force lockouts: the helpdesk side of a user. */
@Singleton
public class UserHelpdeskService {

    @Inject
    @Caller
    Keycloak keycloak;

    @Inject
    UserService users;

    @Inject
    RequiredActionService requiredActions;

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

    public UserCredential setCredentialLabel(String realm, String userId, String username, String credentialId,
            String label) {
        credential(realm, userId, username, credentialId);
        try {
            KeycloakErrors.run(() -> user(realm, userId).setCredentialUserLabel(credentialId, label));
        } catch (ToolCallException e) {
            // Keycloak names the reason in error_description, which the message leaves out
            if (e.getMessage().startsWith("Keycloak returned 409")) {
                throw new ToolCallException("User " + username + " already has a device labelled " + label
                        + ". Nothing was changed.");
            }
            throw e;
        }
        return credential(realm, userId, username, credentialId);
    }

    /**
     * Puts a credential after {@code afterId}, or first when null. Both must be the user's: Keycloak answers 204 and
     * moves nothing for an unknown {@code afterId}.
     */
    public List<UserCredential> moveCredential(String realm, String userId, String username, String credentialId,
            String afterId) {
        credential(realm, userId, username, credentialId);
        if (afterId == null) {
            KeycloakErrors.run(() -> user(realm, userId).moveCredentialToFirst(credentialId));
        } else {
            if (afterId.equals(credentialId)) {
                throw new ToolCallException("A credential cannot move after itself. Nothing was changed.");
            }
            credential(realm, userId, username, afterId);
            KeycloakErrors.run(() -> user(realm, userId).moveCredentialAfter(credentialId, afterId));
        }
        return credentials(realm, userId);
    }

    /**
     * Sends the user an email with links for {@code actions}, after the checks Keycloak would fail on, so nothing is
     * sent half-checked. {@code lifespan}, {@code clientId} and {@code redirectUri} may be null. Returns the summary
     * line for the tool.
     */
    public String sendActionsEmail(String realm, String userId, String expectedUsername, List<String> actions,
            Integer lifespan, String clientId, String redirectUri) {
        if (redirectUri != null && clientId == null) {
            throw new ToolCallException("redirectUri needs clientId, the client whose redirect URIs allow it."
                    + " Nothing was sent.");
        }
        UserDetail user = users.get(realm, userId);
        String username = UserService.requireExpected(realm, userId, user.username(), expectedUsername);
        if (user.email() == null || user.email().isBlank()) {
            throw new ToolCallException("User " + username + " has no email address. Nothing was sent.");
        }
        List<String> enabled = requiredActions.list(realm).stream()
                .filter(RequiredActionSummary::enabled)
                .map(RequiredActionSummary::alias)
                .toList();
        List<String> refused = actions.stream().filter(action -> !enabled.contains(action)).toList();
        if (!refused.isEmpty()) {
            throw new ToolCallException("Not an enabled required action of realm " + realm + ": "
                    + String.join(", ", refused) + ". Enabled: " + String.join(", ", enabled) + ". Nothing was sent.");
        }
        Integer seconds = lifespan != null ? lifespan
                : KeycloakErrors.call(() -> keycloak.realm(realm).toRepresentation()
                        .getActionTokenGeneratedByAdminLifespan());
        try {
            KeycloakErrors.run(() -> user(realm, userId).executeActionsEmail(clientId, redirectUri, lifespan, actions));
        } catch (ToolCallException e) {
            // Keycloak answers 500 "Failed to send ..." when the realm has no SMTP settings or the server refuses
            if (e.getMessage().startsWith("Keycloak returned 500") && e.getMessage().contains("Failed to send")) {
                throw new ToolCallException("Keycloak could not send the email; check the realm's SMTP settings ("
                        + e.getMessage() + "). Nothing was sent.");
            }
            throw e;
        }
        return "Sent " + String.join(", ", actions) + " to " + user.email() + " of user " + username + " in realm "
                + realm + "; the link is valid for "
                + (seconds == null ? "the realm's default time" : seconds + " seconds") + ".";
    }

    /** Reads the user first: Keycloak answers zeros, not 404, for a user id that does not exist. */
    public UserLockout lockout(String realm, String userId) {
        users.get(realm, userId);
        return KeycloakErrors.call(() -> lockout(
                Boolean.TRUE.equals(keycloak.realm(realm).toRepresentation().isBruteForceProtected()),
                keycloak.realm(realm).attackDetection().bruteForceUserStatus(userId)));
    }

    public void clearLockout(String realm, String userId) {
        KeycloakErrors.run(() -> keycloak.realm(realm).attackDetection().clearBruteForceForUser(userId));
    }

    public void clearAllLockouts(String realm) {
        KeycloakErrors.run(() -> keycloak.realm(realm).attackDetection().clearAllBruteForce());
    }

    static UserLockout lockout(boolean protectedRealm, Map<String, Object> status) {
        boolean lockedOut = Boolean.TRUE.equals(status.get("disabled"));
        long notBefore = number(status.get("failedLoginNotBefore"));
        long lastFailure = number(status.get("lastFailure"));
        Object ip = status.get("lastIPFailure");
        return new UserLockout(protectedRealm, lockedOut, (int) number(status.get("numFailures")),
                (int) number(status.get("numTemporaryLockouts")), lastFailure > 0 ? Instant.ofEpochMilli(lastFailure) : null,
                ip == null || "n/a".equals(ip) ? null : ip.toString(),
                lockedOut && notBefore > 0 ? Instant.ofEpochSecond(notBefore) : null);
    }

    private static long number(Object value) {
        return value instanceof Number n ? n.longValue() : 0;
    }

    private UserResource user(String realm, String userId) {
        return keycloak.realm(realm).users().get(userId);
    }

    /** Drops {@code credentialData} and {@code secretData}: hashing and OTP settings help no helpdesk task. */
    static UserCredential credential(CredentialRepresentation credential) {
        return new UserCredential(credential.getId(), credential.getType(), credential.getUserLabel(),
                credential.getCreatedDate() == null ? null : Instant.ofEpochMilli(credential.getCreatedDate()));
    }
}
