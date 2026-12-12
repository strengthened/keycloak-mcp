package io.github.strengthened.keycloakmcp.model;

import java.util.List;
import java.util.Map;

/** A realm's settings, grouped like the realm settings tools: each tool changes one group. */
public record RealmDetail(
        String id,
        String name,
        General general,
        Login login,
        Sessions sessions,
        Tokens tokens,
        String passwordPolicy,
        BruteForce bruteForce,
        Themes themes,
        Localization localization,
        Long adminEventsExpiration,
        String unmanagedAttributePolicy,
        List<String> defaultGroups,
        Smtp smtp) {

    public record General(
            String displayName,
            String displayNameHtml,
            boolean enabled,
            String sslRequired,
            boolean userManagedAccessAllowed,
            boolean organizationsEnabled,
            boolean adminPermissionsEnabled) {
    }

    public record Login(
            boolean registrationAllowed,
            boolean registrationEmailAsUsername,
            boolean editUsernameAllowed,
            boolean resetPasswordAllowed,
            boolean rememberMe,
            boolean verifyEmail,
            boolean loginWithEmailAllowed,
            boolean duplicateEmailsAllowed) {
    }

    /** Timeouts and lifespans in seconds; 0 means unset where Keycloak falls back to another setting. */
    public record Sessions(
            Integer ssoSessionIdleTimeout,
            Integer ssoSessionMaxLifespan,
            Integer ssoSessionIdleTimeoutRememberMe,
            Integer ssoSessionMaxLifespanRememberMe,
            Integer clientSessionIdleTimeout,
            Integer clientSessionMaxLifespan,
            Integer offlineSessionIdleTimeout,
            boolean offlineSessionMaxLifespanEnabled,
            Integer offlineSessionMaxLifespan,
            Integer clientOfflineSessionIdleTimeout,
            Integer clientOfflineSessionMaxLifespan,
            Integer accessCodeLifespanLogin,
            Integer accessCodeLifespanUserAction) {
    }

    /** Lifespans in seconds. */
    public record Tokens(
            String defaultSignatureAlgorithm,
            boolean revokeRefreshToken,
            Integer refreshTokenMaxReuse,
            Integer accessTokenLifespan,
            Integer accessTokenLifespanForImplicitFlow,
            Integer accessCodeLifespan,
            Integer oauth2DeviceCodeLifespan,
            Integer oauth2DevicePollingInterval,
            Integer actionTokenGeneratedByUserLifespan,
            Integer actionTokenGeneratedByAdminLifespan) {
    }

    /** Lockout after failed sign-ins; {@code failureFactor} failures trigger a lockout. */
    public record BruteForce(
            boolean enabled,
            String strategy,
            boolean permanentLockout,
            Integer maxTemporaryLockouts,
            Integer failureFactor,
            Integer waitIncrementSeconds,
            Integer maxFailureWaitSeconds,
            Integer maxDeltaTimeSeconds,
            Integer minimumQuickLoginWaitSeconds,
            Long quickLoginCheckMilliSeconds) {
    }

    /** Theme names; null means the server default. */
    public record Themes(String loginTheme, String accountTheme, String adminTheme, String emailTheme) {
    }

    /** {@code supportedLocales} sorted; empty when none is set. */
    public record Localization(boolean internationalizationEnabled, List<String> supportedLocales, String defaultLocale) {
    }

    /**
     * SMTP settings; {@code passwordSet} says whether a password is stored, never what it is. {@code authType} is
     * {@code basic} or {@code token} (XOAUTH2).
     */
    public record Smtp(
            String host,
            Integer port,
            String from,
            String fromDisplayName,
            String replyTo,
            String replyToDisplayName,
            String envelopeFrom,
            boolean ssl,
            boolean starttls,
            boolean allowUtf8,
            boolean auth,
            String authType,
            String user,
            boolean passwordSet) {

        /** Null for no settings. Keycloak stores every value as a string; a port that is not a number shows as null. */
        public static Smtp of(Map<String, String> smtp) {
            if (smtp == null || smtp.isEmpty()) {
                return null;
            }
            boolean auth = Boolean.parseBoolean(smtp.get("auth"));
            return new Smtp(
                    smtp.get("host"),
                    port(smtp.get("port")),
                    smtp.get("from"),
                    smtp.get("fromDisplayName"),
                    smtp.get("replyTo"),
                    smtp.get("replyToDisplayName"),
                    smtp.get("envelopeFrom"),
                    Boolean.parseBoolean(smtp.get("ssl")),
                    Boolean.parseBoolean(smtp.get("starttls")),
                    Boolean.parseBoolean(smtp.get("allowutf8")),
                    auth,
                    auth ? smtp.getOrDefault("authType", "basic") : null,
                    smtp.get("user"),
                    smtp.get("password") != null && !smtp.get("password").isEmpty());
        }

        private static Integer port(String port) {
            try {
                return port == null ? null : Integer.valueOf(port);
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }
}
