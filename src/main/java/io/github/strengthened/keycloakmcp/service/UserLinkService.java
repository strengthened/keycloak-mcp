package io.github.strengthened.keycloakmcp.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.WebApplicationException;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.UserResource;
import org.keycloak.representations.idm.FederatedIdentityRepresentation;

import io.github.strengthened.keycloakmcp.model.UserConsent;
import io.github.strengthened.keycloakmcp.model.UserFederatedIdentity;
import io.github.strengthened.keycloakmcp.model.UserFilter;
import io.github.strengthened.keycloakmcp.model.UserSummary;
import io.quarkiverse.mcp.server.ToolCallException;

/** A user's ties to the outside: identity provider links and the consents given to clients. */
@Singleton
public class UserLinkService {

    @Inject
    @Caller
    Keycloak keycloak;

    @Inject
    UserService users;

    public List<UserFederatedIdentity> identities(String realm, String userId) {
        return KeycloakErrors.call(() -> user(realm, userId).getFederatedIdentity().stream()
                .map(UserLinkService::identity)
                .toList());
    }

    /**
     * Refuses the two links Keycloak would take: one to a provider the realm does not have, which it then hides,
     * and one to an external account another user already holds.
     */
    public void requireLinkable(String realm, String userId, String provider, String externalUserId) {
        requireProvider(realm, provider);
        UserFilter linked = new UserFilter("", null, null, null, null, null, null, null, null, provider,
                externalUserId, null, null);
        for (UserSummary other : users.search(realm, linked, 0, 2)) {
            if (!other.id().equals(userId)) {
                throw new ToolCallException("External user " + externalUserId + " of " + provider
                        + " is already linked to user " + other.username() + ". Nothing was changed.");
            }
        }
    }

    private void requireProvider(String realm, String provider) {
        KeycloakErrors.run(() -> {
            try {
                keycloak.realm(realm).identityProviders().get(provider).toRepresentation();
            } catch (WebApplicationException e) {
                if (e.getResponse().getStatus() == 404) {
                    throw new ToolCallException("Identity provider " + provider + " not found in realm " + realm);
                }
                throw e;
            }
        });
    }

    public void link(String realm, String userId, String provider, String externalUserId, String externalUsername) {
        FederatedIdentityRepresentation link = new FederatedIdentityRepresentation();
        link.setIdentityProvider(provider);
        link.setUserId(externalUserId);
        link.setUserName(externalUsername);
        KeycloakErrors.checked(() -> user(realm, userId).addFederatedIdentity(provider, link));
    }

    /** The user's link to this provider, or a refusal that names the user. */
    public UserFederatedIdentity identity(String realm, String userId, String username, String provider) {
        return identities(realm, userId).stream()
                .filter(identity -> identity.identityProvider().equals(provider))
                .findFirst()
                .orElseThrow(() -> new ToolCallException("User " + username + " has no link to " + provider));
    }

    /** Whether removing one link leaves the user without another link, a password or a passwordless passkey. */
    public boolean onlyWayToSignIn(String realm, String userId) {
        return identities(realm, userId).size() == 1 && KeycloakErrors.call(() -> user(realm, userId).credentials()
                .stream()
                .noneMatch(c -> "password".equals(c.getType()) || "webauthn-passwordless".equals(c.getType())));
    }

    public void unlink(String realm, String userId, String provider) {
        KeycloakErrors.run(() -> user(realm, userId).removeFederatedIdentity(provider));
    }

    public List<UserConsent> consents(String realm, String userId) {
        return KeycloakErrors.call(() -> user(realm, userId).getConsents().stream()
                .map(UserLinkService::consent)
                .toList());
    }

    /** The consent or offline access this client has from the user, or a refusal that names the user. */
    public UserConsent consent(String realm, String userId, String username, String clientId) {
        return consents(realm, userId).stream()
                .filter(consent -> consent.clientId().equals(clientId))
                .findFirst()
                .orElseThrow(() -> new ToolCallException(
                        "User " + username + " has no consent or offline token for client " + clientId));
    }

    public void revokeConsent(String realm, String userId, String clientId) {
        KeycloakErrors.run(() -> user(realm, userId).revokeConsent(clientId));
    }

    static UserConsent consent(Map<String, Object> consent) {
        List<String> scopes = consent.get("grantedClientScopes") instanceof List<?> granted
                ? granted.stream().map(String::valueOf).sorted().toList()
                : List.of();
        boolean offline = consent.get("additionalGrants") instanceof List<?> grants && grants.stream()
                .anyMatch(grant -> grant instanceof Map<?, ?> map && "Offline Token".equals(map.get("key")));
        return new UserConsent((String) consent.get("clientId"), scopes, instant(consent.get("createdDate")),
                instant(consent.get("lastUpdatedDate")), offline);
    }

    private static Instant instant(Object millis) {
        return millis instanceof Number number ? Instant.ofEpochMilli(number.longValue()) : null;
    }

    private UserResource user(String realm, String userId) {
        return keycloak.realm(realm).users().get(userId);
    }

    private static UserFederatedIdentity identity(FederatedIdentityRepresentation link) {
        return new UserFederatedIdentity(link.getIdentityProvider(), link.getUserId(), link.getUserName());
    }
}
