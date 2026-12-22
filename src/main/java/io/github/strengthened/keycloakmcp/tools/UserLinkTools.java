package io.github.strengthened.keycloakmcp.tools;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.NotBlank;

import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.guard.RequireConfirmFlag;
import io.github.strengthened.keycloakmcp.model.UserConsent;
import io.github.strengthened.keycloakmcp.model.UserFederatedIdentity;
import io.github.strengthened.keycloakmcp.service.UserLinkService;
import io.github.strengthened.keycloakmcp.service.UserService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

@Singleton
public class UserLinkTools {

    private static final String PROVIDER_ARG = "Identity provider alias, as listed by listIdentityProviders";

    @Inject
    UserLinkService links;

    @Inject
    UserService users;

    @Inject
    Confirmation confirmation;

    @Tool(title = "List user identity provider links", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the identity provider accounts a user is linked to: provider alias, the user's id and username at the provider.")
    List<UserFederatedIdentity> listUserFederatedIdentities(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId) {
        return links.identities(realm, userId);
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Link user to identity provider account", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = false), description = "Link a user to an account at an identity provider. Whoever signs in with that account then signs in as this user. An account can be linked to one user only, and a user has one link per provider. Returns the user's links. "
            + Confirmation.ASKS + " Refused for the master realm.")
    List<UserFederatedIdentity> linkUserFederatedIdentity(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = PROVIDER_ARG) @NotBlank String provider,
            @ToolArg(description = "The account's id at the provider (for OIDC, the sub claim)") @NotBlank String externalUserId,
            @ToolArg(description = "The account's username at the provider") @NotBlank String externalUsername,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String username = users.expect(realm, userId, expectedUsername);
        links.requireLinkable(realm, userId, provider, externalUserId);
        confirmation.require("linkUserFederatedIdentity", elicitation, confirm,
                "Link " + UserService.label(username, userId) + " in realm " + realm + " to the " + provider
                        + " account " + externalUsername + " (" + externalUserId + ")? Whoever signs in with that"
                        + " account can then sign in as this user.");
        links.link(realm, userId, provider, externalUserId, externalUsername);
        return links.identities(realm, userId);
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Unlink user from identity provider", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Remove a user's link to an identity provider account. A user without a password or another link may then be unable to sign in. Returns the links left. "
            + Confirmation.ASKS + " Refused for the master realm.")
    List<UserFederatedIdentity> unlinkUserFederatedIdentity(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = PROVIDER_ARG) @NotBlank String provider,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String username = users.expect(realm, userId, expectedUsername);
        UserFederatedIdentity identity = links.identity(realm, userId, username, provider);
        String warning = links.onlyWayToSignIn(realm, userId)
                ? " The user has no password and no other link, so may be unable to sign in afterwards."
                : "";
        confirmation.require("unlinkUserFederatedIdentity", elicitation, confirm,
                "Unlink " + UserService.label(username, userId) + " in realm " + realm + " from the " + provider
                        + " account " + identity.externalUsername() + " (" + identity.externalUserId() + ")?"
                        + warning);
        links.unlink(realm, userId, provider);
        return links.identities(realm, userId);
    }

    @Tool(title = "List user consents", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the clients a user granted access to: the granted client scopes, when, and whether the client holds offline tokens.")
    List<UserConsent> listUserConsents(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId) {
        return links.consents(realm, userId);
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Revoke user consent", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Revoke a user's consent for a client and end the client's offline tokens for that user; a client with only offline tokens loses those. Revoking a consent also stops the client's refresh tokens. The user's login sessions stay. "
            + Confirmation.ASKS + " Refused for the master realm.")
    String revokeUserConsent(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = "clientId of the client, as listed by listUserConsents") @NotBlank String clientId,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String username = users.expect(realm, userId, expectedUsername);
        UserConsent consent = links.consent(realm, userId, username, clientId);
        confirmation.require("revokeUserConsent", elicitation, confirm,
                revokeQuestion(realm, userId, username, consent));
        links.revokeConsent(realm, userId, clientId);
        return "Revoked the access of client " + clientId + " to user " + username + " in realm " + realm;
    }

    static String revokeQuestion(String realm, String userId, String username, UserConsent consent) {
        String scopes = consent.grantedClientScopes().isEmpty()
                ? ""
                : " Granted scopes: " + String.join(", ", consent.grantedClientScopes()) + ".";
        String offline = consent.offlineAccess() ? " Its offline tokens for the user stop working." : "";
        return "Revoke the access of client " + consent.clientId() + " to " + UserService.label(username, userId)
                + " in realm " + realm + "?" + scopes + offline;
    }

}
