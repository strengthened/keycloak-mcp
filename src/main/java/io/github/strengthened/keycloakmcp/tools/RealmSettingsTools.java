package io.github.strengthened.keycloakmcp.tools;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.RealmRepresentation.BruteForceStrategy;

import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.model.RealmDetail;
import io.github.strengthened.keycloakmcp.model.SslRequired;
import io.github.strengthened.keycloakmcp.model.UnmanagedAttributes;
import io.github.strengthened.keycloakmcp.service.RealmSettingsService;
import io.github.strengthened.keycloakmcp.service.RealmSettingsService.Check;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolGuardrails;

/**
 * Realm settings, one tool per group of getRealm. Only the settings given change; every change is a realm-level
 * change the user confirms, shown as {@code old → new}.
 */
@Singleton
public class RealmSettingsTools {

    static final String CHANGES = " Only the settings given change; a call that changes nothing asks nothing. Every change is a realm-level change and "
            + Confirmation.ASKS_LOWER
            + " The question lists each changed setting as old → new. Returns the realm as getRealm shows it. Refused for the master realm.";

    @Inject
    Confirmation confirmation;

    @Inject
    RealmSettingsService settings;

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update realm general settings", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Change a realm's general settings: display name, HTML display name, enabled flag, SSL requirement, user-managed access, organizations and fine-grained admin permissions."
            + CHANGES)
    RealmDetail updateRealmGeneral(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Name shown on login pages") Optional<String> displayName,
            @ToolArg(description = "Name shown on login pages as HTML; Keycloak stores it as given") Optional<String> displayNameHtml,
            @ToolArg(description = "false stops every sign-in to the realm") Optional<Boolean> enabled,
            @ToolArg(description = "Which requests must use HTTPS: NONE, EXTERNAL (all but private addresses) or ALL") Optional<SslRequired> sslRequired,
            @ToolArg(description = "Whether users may manage access to their own resources (User-Managed Access)") Optional<Boolean> userManagedAccessAllowed,
            @ToolArg(description = "Whether the realm uses organizations") Optional<Boolean> organizationsEnabled,
            @ToolArg(description = "Whether fine-grained admin permissions are on; turning them off keeps their policies") Optional<Boolean> adminPermissionsEnabled,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return update("updateRealmGeneral", realm, patch(
                "displayName", displayName,
                "displayNameHtml", displayNameHtml,
                "enabled", enabled,
                "sslRequired", sslRequired.map(SslRequired::keycloakValue),
                "userManagedAccessAllowed", userManagedAccessAllowed,
                "organizationsEnabled", organizationsEnabled,
                "adminPermissionsEnabled", adminPermissionsEnabled), RealmSettingsService.NO_CHECK, confirm, elicitation);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update realm login settings", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Change a realm's login settings: self-registration, email as username, editable usernames, forgot password, remember me, email verification, login with email and duplicate emails. Email as username and duplicate emails cannot both be on."
            + CHANGES)
    RealmDetail updateRealmLogin(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Whether users can register themselves on the login page") Optional<Boolean> registrationAllowed,
            @ToolArg(description = "Whether the email address is the username; needs duplicateEmailsAllowed off") Optional<Boolean> registrationEmailAsUsername,
            @ToolArg(description = "Whether users can change their username") Optional<Boolean> editUsernameAllowed,
            @ToolArg(description = "Whether the login page offers \"forgot password\"") Optional<Boolean> resetPasswordAllowed,
            @ToolArg(description = "Whether the login page offers \"remember me\"") Optional<Boolean> rememberMe,
            @ToolArg(description = "Whether users must verify their email address") Optional<Boolean> verifyEmail,
            @ToolArg(description = "Whether users can log in with their email address") Optional<Boolean> loginWithEmailAllowed,
            @ToolArg(description = "Whether several users may share one email address") Optional<Boolean> duplicateEmailsAllowed,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return update("updateRealmLogin", realm, patch(
                "registrationAllowed", registrationAllowed,
                "registrationEmailAsUsername", registrationEmailAsUsername,
                "editUsernameAllowed", editUsernameAllowed,
                "resetPasswordAllowed", resetPasswordAllowed,
                "rememberMe", rememberMe,
                "verifyEmail", verifyEmail,
                "loginWithEmailAllowed", loginWithEmailAllowed,
                "duplicateEmailsAllowed", duplicateEmailsAllowed), RealmSettingsTools::uniqueEmailsForEmailAsUsername,
                confirm, elicitation);
    }

    /** Keycloak silently keeps email as username off when duplicate emails are allowed. */
    static void uniqueEmailsForEmailAsUsername(RealmRepresentation current, Map<String, Object> patch) {
        boolean emailAsUsername = (Boolean) patch.getOrDefault("registrationEmailAsUsername",
                Boolean.TRUE.equals(current.isRegistrationEmailAsUsername()));
        boolean duplicates = (Boolean) patch.getOrDefault("duplicateEmailsAllowed",
                Boolean.TRUE.equals(current.isDuplicateEmailsAllowed()));
        if (emailAsUsername && duplicates) {
            throw new ToolCallException("registrationEmailAsUsername and duplicateEmailsAllowed cannot both be on: with"
                    + " the email as username, each email must belong to one user. Nothing was changed.");
        }
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update realm session settings", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Change a realm's session timeouts and lifespans, in seconds: SSO sessions (also with remember me), client sessions, offline sessions, client offline sessions, and the login and login action timeouts. 0 means unset where Keycloak falls back to another setting. Shortening them ends existing sessions sooner."
            + CHANGES)
    RealmDetail updateRealmSessions(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Seconds an SSO session may stay idle") Optional<@Min(0) Integer> ssoSessionIdleTimeout,
            @ToolArg(description = "Seconds an SSO session may last") Optional<@Min(0) Integer> ssoSessionMaxLifespan,
            @ToolArg(description = "Idle seconds with remember me; 0 uses ssoSessionIdleTimeout") Optional<@Min(0) Integer> ssoSessionIdleTimeoutRememberMe,
            @ToolArg(description = "Lifespan seconds with remember me; 0 uses ssoSessionMaxLifespan") Optional<@Min(0) Integer> ssoSessionMaxLifespanRememberMe,
            @ToolArg(description = "Seconds a client session may stay idle; 0 uses the SSO session's") Optional<@Min(0) Integer> clientSessionIdleTimeout,
            @ToolArg(description = "Seconds a client session may last; 0 uses the SSO session's") Optional<@Min(0) Integer> clientSessionMaxLifespan,
            @ToolArg(description = "Seconds an offline session may stay idle") Optional<@Min(0) Integer> offlineSessionIdleTimeout,
            @ToolArg(description = "Whether offline sessions have a maximum lifespan") Optional<Boolean> offlineSessionMaxLifespanEnabled,
            @ToolArg(description = "Seconds an offline session may last, when the maximum is on") Optional<@Min(0) Integer> offlineSessionMaxLifespan,
            @ToolArg(description = "Seconds a client offline session may stay idle; 0 uses the offline session's") Optional<@Min(0) Integer> clientOfflineSessionIdleTimeout,
            @ToolArg(description = "Seconds a client offline session may last; 0 uses the offline session's") Optional<@Min(0) Integer> clientOfflineSessionMaxLifespan,
            @ToolArg(description = "Seconds a user has to complete the login") Optional<@Min(0) Integer> accessCodeLifespanLogin,
            @ToolArg(description = "Seconds a user has to complete a login action, such as updating the password") Optional<@Min(0) Integer> accessCodeLifespanUserAction,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return update("updateRealmSessions", realm, patch(
                "ssoSessionIdleTimeout", ssoSessionIdleTimeout,
                "ssoSessionMaxLifespan", ssoSessionMaxLifespan,
                "ssoSessionIdleTimeoutRememberMe", ssoSessionIdleTimeoutRememberMe,
                "ssoSessionMaxLifespanRememberMe", ssoSessionMaxLifespanRememberMe,
                "clientSessionIdleTimeout", clientSessionIdleTimeout,
                "clientSessionMaxLifespan", clientSessionMaxLifespan,
                "offlineSessionIdleTimeout", offlineSessionIdleTimeout,
                "offlineSessionMaxLifespanEnabled", offlineSessionMaxLifespanEnabled,
                "offlineSessionMaxLifespan", offlineSessionMaxLifespan,
                "clientOfflineSessionIdleTimeout", clientOfflineSessionIdleTimeout,
                "clientOfflineSessionMaxLifespan", clientOfflineSessionMaxLifespan,
                "accessCodeLifespanLogin", accessCodeLifespanLogin,
                "accessCodeLifespanUserAction", accessCodeLifespanUserAction), RealmSettingsService.NO_CHECK, confirm,
                elicitation);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update brute force detection", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Change a realm's brute force detection: on or off, the lockout strategy, permanent or temporary lockouts, and the failure count and wait times. Turning it off removes the lockout protection; a permanent lockout disables users until an administrator enables them."
            + CHANGES)
    RealmDetail updateBruteForce(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Whether failed logins lock users out") Optional<Boolean> enabled,
            @ToolArg(description = "How the wait grows: LINEAR (by waitIncrementSeconds per lockout) or MULTIPLE (multiplied each lockout)") Optional<BruteForceStrategy> strategy,
            @ToolArg(description = "Whether a lockout disables the user until an administrator enables them") Optional<Boolean> permanentLockout,
            @ToolArg(description = "Temporary lockouts before a permanent one; 0 never makes it permanent") Optional<@Min(0) Integer> maxTemporaryLockouts,
            @ToolArg(description = "Failed logins that trigger a lockout") Optional<@Min(1) Integer> failureFactor,
            @ToolArg(description = "Seconds a temporary lockout adds") Optional<@Min(0) Integer> waitIncrementSeconds,
            @ToolArg(description = "Longest temporary lockout, in seconds") Optional<@Min(0) Integer> maxFailureWaitSeconds,
            @ToolArg(description = "Seconds after which the failure count resets") Optional<@Min(0) Integer> maxDeltaTimeSeconds,
            @ToolArg(description = "Seconds a user waits after logins that come too quickly") Optional<@Min(0) Integer> minimumQuickLoginWaitSeconds,
            @ToolArg(description = "Milliseconds between two logins below which they count as too quick") Optional<@Min(0) Long> quickLoginCheckMilliSeconds,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return update("updateBruteForce", realm, patch(
                "bruteForceProtected", enabled,
                "bruteForceStrategy", strategy,
                "permanentLockout", permanentLockout,
                "maxTemporaryLockouts", maxTemporaryLockouts,
                "failureFactor", failureFactor,
                "waitIncrementSeconds", waitIncrementSeconds,
                "maxFailureWaitSeconds", maxFailureWaitSeconds,
                "maxDeltaTimeSeconds", maxDeltaTimeSeconds,
                "minimumQuickLoginWaitSeconds", minimumQuickLoginWaitSeconds,
                "quickLoginCheckMilliSeconds", quickLoginCheckMilliSeconds), RealmSettingsService.NO_CHECK, confirm,
                elicitation);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update realm token settings", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Change a realm's token settings: the default signature algorithm (it needs an active signing key of the realm), refresh token revocation and reuse, and the lifespans, in seconds, of access tokens, authorization codes, device codes and action tokens."
            + CHANGES)
    RealmDetail updateRealmTokens(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Algorithm that signs tokens, such as RS256; the realm needs an active signing key for it") Optional<String> defaultSignatureAlgorithm,
            @ToolArg(description = "Whether a refresh token can be used only refreshTokenMaxReuse + 1 times") Optional<Boolean> revokeRefreshToken,
            @ToolArg(description = "Extra uses of a refresh token when revokeRefreshToken is on") Optional<@Min(0) Integer> refreshTokenMaxReuse,
            @ToolArg(description = "Seconds an access token is valid") Optional<@Min(0) Integer> accessTokenLifespan,
            @ToolArg(description = "Seconds an access token from the implicit flow is valid") Optional<@Min(0) Integer> accessTokenLifespanForImplicitFlow,
            @ToolArg(description = "Seconds a client has to exchange an authorization code") Optional<@Min(0) Integer> accessCodeLifespan,
            @ToolArg(description = "Seconds a device code is valid (device authorization grant)") Optional<@Min(0) Integer> oauth2DeviceCodeLifespan,
            @ToolArg(description = "Seconds a device waits between token polls") Optional<@Min(1) Integer> oauth2DevicePollingInterval,
            @ToolArg(description = "Seconds a user-requested action token, such as an email link, is valid") Optional<@Min(0) Integer> actionTokenGeneratedByUserLifespan,
            @ToolArg(description = "Seconds an admin-requested action token, such as an execute-actions email, is valid") Optional<@Min(0) Integer> actionTokenGeneratedByAdminLifespan,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return update("updateRealmTokens", realm, patch(
                "defaultSignatureAlgorithm", defaultSignatureAlgorithm,
                "revokeRefreshToken", revokeRefreshToken,
                "refreshTokenMaxReuse", refreshTokenMaxReuse,
                "accessTokenLifespan", accessTokenLifespan,
                "accessTokenLifespanForImplicitFlow", accessTokenLifespanForImplicitFlow,
                "accessCodeLifespan", accessCodeLifespan,
                "oauth2DeviceCodeLifespan", oauth2DeviceCodeLifespan,
                "oauth2DevicePollingInterval", oauth2DevicePollingInterval,
                "actionTokenGeneratedByUserLifespan", actionTokenGeneratedByUserLifespan,
                "actionTokenGeneratedByAdminLifespan", actionTokenGeneratedByAdminLifespan),
                (current, patch) -> settings.requireSigningKey(realm, patch), confirm, elicitation);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Set password policy", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Set a realm's password policy, replacing the current one. The policy is Keycloak's policy string, such as \"length(12) and notUsername and passwordHistory(3)\"; an empty string removes the policy. Keycloak checks the policy and names the problem. The policy applies to passwords set from now on."
            + CHANGES)
    RealmDetail setPasswordPolicy(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Policy string, such as length(12) and notUsername; empty removes the policy") @NotNull String policy,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return update("setPasswordPolicy", realm, patch("passwordPolicy", Optional.of(policy)),
                RealmSettingsService.NO_CHECK, confirm, elicitation);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update realm themes and locales", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Change a realm's login, account, admin and email themes and its localization: internationalization, supported locales and the default locale. A theme must be installed on the server (an empty string resets it to the server default); supported locales must be locales of the realm's login theme after the change, the default locale must be supported, and internationalization needs a supported locale."
            + CHANGES)
    RealmDetail updateRealmThemes(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Login theme name; empty for the server default") Optional<String> loginTheme,
            @ToolArg(description = "Account console theme name; empty for the server default") Optional<String> accountTheme,
            @ToolArg(description = "Admin console theme name; empty for the server default") Optional<String> adminTheme,
            @ToolArg(description = "Email theme name; empty for the server default") Optional<String> emailTheme,
            @ToolArg(description = "Whether users can pick a language") Optional<Boolean> internationalizationEnabled,
            @ToolArg(description = "Locales users can pick, replacing the list, for example [\"en\", \"de\"]") Optional<List<String>> supportedLocales,
            @ToolArg(description = "Locale used when the user picked none; one of the supported locales, empty for none") Optional<String> defaultLocale,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return update("updateRealmThemes", realm, patch(
                "loginTheme", loginTheme,
                "accountTheme", accountTheme,
                "adminTheme", adminTheme,
                "emailTheme", emailTheme,
                "internationalizationEnabled", internationalizationEnabled,
                "supportedLocales", supportedLocales,
                "defaultLocale", defaultLocale), settings::requireThemes, confirm, elicitation);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Set unmanaged attribute policy", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Set what a realm's user profile does with user attributes it does not declare: DISABLED (they are not kept), ENABLED (users and admins can see and change them), ADMIN_VIEW (only admins see them) or ADMIN_EDIT (only admins see and change them). The declared attributes stay as they are."
            + CHANGES)
    RealmDetail setUnmanagedAttributePolicy(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "DISABLED, ENABLED, ADMIN_VIEW or ADMIN_EDIT") @NotNull UnmanagedAttributes policy,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return settings.setUnmanagedAttributePolicy(realm, policy, question -> confirmation.require(
                "setUnmanagedAttributePolicy", elicitation, confirm, question + " Proceed?",
                question + " Call again with confirm=true to proceed."));
    }

    private RealmDetail update(String tool, String realm, Map<String, Object> patch, Check check, boolean confirm,
            Elicitation elicitation) {
        return settings.update(realm, patch, check, question -> confirmation.require(tool, elicitation, confirm,
                question + " Proceed?", question + " Call again with confirm=true to proceed."));
    }

    /** Pairs of realm representation JSON field and optional argument, in argument order; empty arguments are skipped. */
    static Map<String, Object> patch(Object... pairs) {
        Map<String, Object> patch = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            String field = (String) pairs[i];
            ((Optional<?>) pairs[i + 1]).ifPresent(value -> patch.put(field, value));
        }
        return patch;
    }
}
