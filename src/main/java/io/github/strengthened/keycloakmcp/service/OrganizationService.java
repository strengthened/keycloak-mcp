package io.github.strengthened.keycloakmcp.service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;

import io.github.strengthened.keycloakmcp.model.OrganizationDetail;
import io.github.strengthened.keycloakmcp.model.OrganizationSummary;
import io.quarkiverse.mcp.server.ToolCallException;

/** Organizations through {@link OrganizationsProxy}, as raw maps, so fields this server does not know survive. */
@Singleton
public class OrganizationService {

    static final String NOT_ENABLED = "Organizations not enabled for this realm.";
    static final String ENABLE_HINT = " Turn it on with updateRealmGeneralSettings (organizationsEnabled=true).";
    private static final Pattern UUID = Pattern
            .compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    @Inject
    @Caller
    Keycloak keycloak;

    OrganizationsProxy proxy() {
        return keycloak.proxy(OrganizationsProxy.class);
    }

    /** Every organization call goes through here, so a realm without organizations gets the hint. */
    static <T> T call(Supplier<T> action) {
        try {
            return KeycloakErrors.call(action);
        } catch (ToolCallException e) {
            if (e.getMessage() != null && e.getMessage().endsWith(NOT_ENABLED)) {
                throw new ToolCallException(e.getMessage() + ENABLE_HINT);
            }
            throw e;
        }
    }

    public List<OrganizationSummary> list(String realm, String search, int first, int max) {
        return call(() -> proxy().search(realm, search.isBlank() ? null : search, null, first, max, true)).stream()
                .map(OrganizationService::summary)
                .toList();
    }

    public OrganizationDetail get(String realm, String organization) {
        Map<String, Object> org = resolve(realm, organization);
        String id = string(org, "id");
        long members = call(() -> proxy().memberCount(realm, id));
        List<OrganizationDetail.IdentityProviderLink> links = call(() -> proxy().identityProviders(realm, id))
                .stream()
                .map(provider -> link(provider, id))
                .toList();
        return detail(org, members, links);
    }

    /**
     * The organization an id or an exact name names, in full (attributes included). Exact search also matches a
     * domain, so only the entry whose name equals the value counts.
     */
    public Map<String, Object> resolve(String realm, String organization) {
        if (UUID.matcher(organization).matches()) {
            try {
                return call(() -> proxy().get(realm, organization));
            } catch (ToolCallException e) {
                if (e.getMessage() != null && e.getMessage().endsWith("Organization not found.")) {
                    throw notFound(realm, organization);
                }
                throw e;
            }
        }
        // a name is unique, and exact search adds at most the one organization owning a domain of that value
        return call(() -> proxy().search(realm, organization, true, 0, 10, false)).stream()
                .filter(org -> organization.equals(org.get("name")))
                .findFirst()
                .orElseThrow(() -> notFound(realm, organization));
    }

    static ToolCallException notFound(String realm, String organization) {
        return new ToolCallException("Organization " + organization + " not found in realm " + realm);
    }

    static OrganizationSummary summary(Map<String, Object> org) {
        return new OrganizationSummary(string(org, "id"), string(org, "name"), string(org, "alias"),
                bool(org, "enabled"), maps(org, "domains").stream().map(domain -> string(domain, "name")).toList());
    }

    @SuppressWarnings("unchecked")
    static OrganizationDetail detail(Map<String, Object> org, long members,
            List<OrganizationDetail.IdentityProviderLink> links) {
        Map<String, List<String>> attributes = org.get("attributes") instanceof Map<?, ?> map
                ? (Map<String, List<String>>) map
                : Map.of();
        return new OrganizationDetail(string(org, "id"), string(org, "name"), string(org, "alias"),
                bool(org, "enabled"), string(org, "description"), string(org, "redirectUrl"), attributes,
                maps(org, "domains").stream()
                        .map(domain -> new OrganizationDetail.Domain(string(domain, "name"), bool(domain, "verified"),
                                bool(domain, "autoRedirect"), string(domain, "identityProviderAlias")))
                        .toList(),
                members, links);
    }

    /** A provider's link to the organization {@code id}, from the provider's {@code organizationLinks}. */
    static OrganizationDetail.IdentityProviderLink link(Map<String, Object> provider, String id) {
        Map<String, Object> link = maps(provider, "organizationLinks").stream()
                .filter(candidate -> id.equals(candidate.get("organizationId")))
                .findFirst()
                .orElse(Map.of());
        return new OrganizationDetail.IdentityProviderLink(string(provider, "alias"), bool(provider, "enabled"),
                !Boolean.FALSE.equals(link.get("autoMembership")),
                Objects.requireNonNullElse(string(link, "membershipType"), "UNMANAGED"));
    }

    static String string(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? null : value.toString();
    }

    static boolean bool(Map<String, Object> map, String key) {
        return Boolean.TRUE.equals(map.get(key));
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> maps(Map<String, Object> map, String key) {
        return map.get(key) instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }
}
