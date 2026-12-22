package io.github.strengthened.keycloakmcp.observability;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Turns a Keycloak Admin API path into a route template that holds no realm name, id or object name, for metric tags
 * and span attributes. A segment stays only if it is one of the fixed words of the admin client's {@code @Path}
 * values; every other segment becomes {@code {id}}, and the segment after {@code realms} becomes {@code {realm}}.
 */
public final class AdminRoutes {

    /** Returned for anything outside {@code /admin} and {@code /realms}. */
    public static final String OTHER = "other";

    // Every literal segment of the @Path values in org.keycloak.admin.client.resource (admin client 26.0.13), plus
    // the token endpoint's segments
    private static final Set<String> FIXED = Set.of("activate", "add-models", "admin", "admin-events", "aggregate",
            "associatedPolicies", "attack-detection", "authentication", "authenticator-providers", "authz",
            "available", "brute-force", "certificates", "children", "clear-crl-cache", "clear-keys-cache",
            "clear-realm-cache", "clear-user-cache", "client", "client-authenticator-providers",
            "client-description-converter", "client-policies", "client-registration-policy", "client-scope",
            "client-scopes", "client-secret", "client-session-stats", "client-types", "clients",
            "clients-initial-access", "components", "composite", "composites", "config", "config-description",
            "configured-user-storage-credential-types", "consents", "copy", "count", "credentials", "deactivate",
            "default-client-scopes", "default-default-client-scopes", "default-groups",
            "default-optional-client-scopes", "dependentPolicies", "disable-credential-types", "download", "evaluate",
            "evaluate-scopes", "events", "execute-actions-email", "execution", "executions", "export",
            "federated-identity", "flow", "flows", "form-action-providers", "form-providers", "generate",
            "generate-and-download", "generate-example-access-token", "generate-example-id-token",
            "generate-example-userinfo", "group", "group-by-path", "groups", "identity-provider",
            "identity-providers", "impersonation", "import", "import-config", "installation", "instances",
            "invitations", "invite-existing-user", "invite-user", "issued-credentials", "js", "keys",
            "ldap-server-capabilities", "localization", "logout", "logout-all", "lower-priority", "management",
            "mapper-types", "mappers", "members", "membership-type", "metadata", "migrate", "models", "moveAfter",
            "moveToFirst", "nodes",
            "offline-session-count", "offline-sessions", "optional-client-scopes", "organizations", "partial-export",
            "partialImport", "per-client-config-description", "permission", "permissions", "policies", "policy",
            "profile", "profiles", "protocol", "protocol-mappers", "providers", "push-revocation", "raise-priority",
            "realm", "realms", "regex", "register-required-action", "registration-access-token", "reload-keys",
            "remove-imported-users", "required-actions", "resend", "reset-password", "reset-password-email",
            "resource", "resource-server", "resources", "role", "role-mappings", "roles", "roles-by-id", "rotated",
            "scheduled", "scope", "scope-mappings", "scopes", "search", "send-credential-offer", "send-verify-email",
            "serverinfo", "service-account-user", "session-count", "sessions", "settings", "sub-component-types",
            "sync", "test-nodes-available", "testLDAPConnection", "testSMTPConnection", "time", "unlink-users",
            "unmanagedAttributes", "unregistered-required-actions", "upload", "upload-certificate", "user",
            "user-sessions", "user-storage", "userLabel", "users", "vc", "workflows",
            "openid-connect", "token");

    private AdminRoutes() {
    }

    /**
     * @param path a request path, with or without a query string and a context path before {@code /admin} or
     *        {@code /realms}
     * @return the route template, or {@link #OTHER}
     */
    public static String template(String path) {
        if (path == null) {
            return OTHER;
        }
        int query = path.indexOf('?');
        List<String> segments = new ArrayList<>();
        for (String segment : (query < 0 ? path : path.substring(0, query)).split("/")) {
            if (!segment.isEmpty()) {
                segments.add(segment);
            }
        }
        int start = startOf(segments);
        if (start < 0) {
            return OTHER;
        }
        StringBuilder template = new StringBuilder();
        for (int i = start; i < segments.size(); i++) {
            String segment = segments.get(i);
            boolean realmName = i > start && "realms".equals(segments.get(i - 1));
            template.append('/').append(realmName ? "{realm}" : FIXED.contains(segment) ? segment : "{id}");
        }
        return template.toString();
    }

    /** Index of the first {@code admin} or {@code realms} segment, skipping a context path such as {@code /auth}. */
    private static int startOf(List<String> segments) {
        for (int i = 0; i < segments.size(); i++) {
            String segment = segments.get(i);
            if ("admin".equals(segment) || "realms".equals(segment)) {
                return i;
            }
            if (i > 0) {
                // shortcut: one context path segment at most, as Keycloak's legacy /auth; deeper prefixes are other
                return -1;
            }
        }
        return -1;
    }
}
