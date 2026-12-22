package io.github.strengthened.keycloakmcp.tools;

import java.util.List;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.guard.RequireConfirmFlag;
import io.github.strengthened.keycloakmcp.model.UserCredential;
import io.github.strengthened.keycloakmcp.model.UserLockout;
import io.github.strengthened.keycloakmcp.service.UserHelpdeskService;
import io.github.strengthened.keycloakmcp.service.UserService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

@Singleton
public class UserHelpdeskTools {

    @Inject
    UserHelpdeskService helpdesk;

    @Inject
    UserService users;

    @Inject
    Confirmation confirmation;

    @Tool(title = "List user credentials", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List a user's credentials (password, OTP devices, passkeys and so on) with id, type, the label the user gave it and creation time, in the order Keycloak tries them. Never returns credential data.")
    List<UserCredential> listUserCredentials(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId) {
        return helpdesk.credentials(realm, userId);
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Delete user credential", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Delete one of a user's credentials, such as a lost OTP device; listUserCredentials shows the ids. The user must set it up again, and without a password cannot log in with one. "
            + Confirmation.ASKS + " Refused for the master realm.")
    String deleteUserCredential(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = "Credential id, as listed by listUserCredentials") @NotBlank String credentialId,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String username = users.expect(realm, userId, expectedUsername);
        UserCredential credential = helpdesk.credential(realm, userId, username, credentialId);
        confirmation.require("deleteUserCredential", elicitation, confirm, deleteQuestion(realm, userId, username,
                credential));
        helpdesk.deleteCredential(realm, userId, credentialId);
        return "Deleted the " + credential.type() + " credential " + credentialId + " of user " + username
                + " in realm " + realm;
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Set user credential label", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Set the label of one of a user's credentials, the name the user sees for a device. OTP devices of one user need different labels. Refused for the master realm.")
    UserCredential setUserCredentialLabel(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = "Credential id, as listed by listUserCredentials") @NotBlank String credentialId,
            @ToolArg(description = "New label") @NotBlank String label) {
        String username = users.expect(realm, userId, expectedUsername);
        return helpdesk.setCredentialLabel(realm, userId, username, credentialId, label);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Move user credential", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Change the order in which Keycloak tries a user's credentials, for example to make one OTP device the default. Puts the credential after afterCredentialId, or first when it is omitted. Returns the credentials in their new order. Refused for the master realm.")
    List<UserCredential> moveUserCredential(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = "Id of the credential to move, as listed by listUserCredentials") @NotBlank String credentialId,
            @ToolArg(description = "Id of the credential it should follow; omit to move it first") Optional<String> afterCredentialId) {
        String username = users.expect(realm, userId, expectedUsername);
        return helpdesk.moveCredential(realm, userId, username, credentialId, afterCredentialId.orElse(null));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Send actions email", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = true), description = "Email a user a link to carry out required actions, such as UPDATE_PASSWORD, CONFIGURE_TOTP or VERIFY_EMAIL (a verification email). Each action must be enabled in the realm (listRequiredActions). The realm needs working SMTP settings. Each call sends a new email. Refused for the master realm.")
    String sendActionsEmail(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername,
            @ToolArg(description = "Required action aliases, e.g. [\"UPDATE_PASSWORD\"]") @NotEmpty List<@NotBlank String> actions,
            @ToolArg(description = "How long the link stays valid, in seconds; default: the realm's lifespan for admin-sent actions (12 hours unless changed)") Optional<@Min(1) Integer> lifespanSeconds,
            @ToolArg(description = "clientId of the client to return to after the actions; needed with redirectUri") Optional<String> clientId,
            @ToolArg(description = "Where to send the user afterwards; must be a redirect URI the client allows") Optional<String> redirectUri) {
        return helpdesk.sendActionsEmail(realm, userId, expectedUsername, actions, lifespanSeconds.orElse(null),
                clientId.orElse(null), redirectUri.orElse(null));
    }

    @Tool(title = "Get user lockout", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Show whether brute-force protection locks a user out: failures, temporary lockouts, the last failure and its IP address, and when a temporary lockout ends. bruteForceProtected says whether the realm counts failures at all.")
    UserLockout getUserLockout(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId) {
        return helpdesk.lockout(realm, userId);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Clear user lockout", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Clear a user's brute-force failures and lockout, so the user can log in again at once. Refused for the master realm.")
    String clearUserLockout(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = UserService.EXPECTED_ARG) @NotBlank String expectedUsername) {
        String username = users.expect(realm, userId, expectedUsername);
        helpdesk.clearLockout(realm, userId);
        return "Cleared the brute-force lockout of user " + username + " in realm " + realm;
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Clear all lockouts", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Clear the brute-force failures and lockouts of every user of a realm, for example after an attack has stopped. "
            + Confirmation.ASKS + " Refused for the master realm.")
    String clearAllLockouts(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        confirmation.require("clearAllLockouts", elicitation, confirm, "Clear the brute-force lockouts of every user"
                + " in realm " + realm + "? Locked-out users can try again at once.");
        helpdesk.clearAllLockouts(realm);
        return "Cleared the brute-force lockouts of every user in realm " + realm;
    }

    static String deleteQuestion(String realm, String userId, String username, UserCredential credential) {
        String label = credential.userLabel() == null ? "" : " \"" + credential.userLabel() + "\"";
        String effect = "password".equals(credential.type())
                ? "Until a new password is set, the user cannot log in with a password."
                : "The user must set it up again.";
        return "Delete the " + credential.type() + " credential" + label + " (" + credential.id() + ") of "
                + UserService.label(username, userId) + " in realm " + realm + "? " + effect;
    }
}
