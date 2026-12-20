package io.github.strengthened.keycloakmcp.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.core.Response;

import org.keycloak.admin.client.Keycloak;

import io.github.strengthened.keycloakmcp.model.OrganizationDetail;
import io.github.strengthened.keycloakmcp.model.OrganizationInput;
import io.github.strengthened.keycloakmcp.model.OrganizationInvitation;
import io.github.strengthened.keycloakmcp.model.OrganizationMember;
import io.github.strengthened.keycloakmcp.model.OrganizationSummary;
import io.quarkiverse.mcp.server.ToolCallException;

/** Organizations through {@link OrganizationsProxy}, as raw maps, so fields this server does not know survive. */
@Singleton
public class OrganizationService {

    static final String NOT_ENABLED = "Organizations not enabled for this realm.";
    static final String SEND_FAILED = "Failed to send invite email";
    static final String SMTP_HINT = ". Check the realm's SMTP settings with testSmtpSettings.";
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

    public OrganizationDetail create(String realm, OrganizationInput input) {
        Map<String, Object> org = new LinkedHashMap<>();
        org.put("enabled", true);
        org.put("alias", input.alias());
        apply(org, input);
        String id = call(() -> KeycloakErrors.createdId(() -> proxy().create(realm, withoutNulls(org))));
        return get(realm, id);
    }

    /**
     * Merges the supplied fields into the organization as Keycloak stores it, so keys this server does not know keep
     * their values.
     *
     * @param confirmDisable runs only when the call disables an enabled organization; it gets the organization's
     *        label and throws to refuse
     */
    public OrganizationDetail update(String realm, String organization, OrganizationInput input,
            Consumer<String> confirmDisable) {
        String id = string(resolve(realm, organization), "id");
        Map<String, Object> org = new LinkedHashMap<>(call(() -> proxy().get(realm, id)));
        if (bool(org, "enabled") && Boolean.FALSE.equals(input.enabled())) {
            confirmDisable.accept(label(org));
        }
        apply(org, input);
        run(() -> proxy().update(realm, id, org));
        return get(realm, id);
    }

    public List<OrganizationMember> members(String realm, String organization, String search, String membershipType,
            int first, int max) {
        String id = string(resolve(realm, organization), "id");
        return call(() -> proxy().members(realm, id, search.isBlank() ? null : search, membershipType, first, max))
                .stream()
                .map(OrganizationService::member)
                .toList();
    }

    static OrganizationMember member(Map<String, Object> member) {
        return new OrganizationMember(string(member, "id"), string(member, "username"), string(member, "email"),
                string(member, "firstName"), string(member, "lastName"), bool(member, "enabled"),
                string(member, "membershipType"));
    }

    public List<OrganizationSummary> userOrganizations(String realm, String userId) {
        return call(() -> proxy().userOrganizations(realm, userId, true)).stream()
                .map(OrganizationService::summary)
                .toList();
    }

    /** Adds the user; returns the organization's label. */
    public String addMember(String realm, String organization, String userId) {
        Map<String, Object> org = resolve(realm, organization);
        run(() -> proxy().addMember(realm, string(org, "id"), userId));
        return label(org);
    }

    /**
     * Removes the member; returns the organization's label.
     *
     * @param confirm gets the organization's label and the member's membership type; it throws to refuse
     */
    public String removeMember(String realm, String organization, String userId, String userLabel,
            BiConsumer<String, String> confirm) {
        Map<String, Object> org = resolve(realm, organization);
        String id = string(org, "id");
        Map<String, Object> member = member(realm, org, userId, userLabel);
        confirm.accept(label(org), Objects.requireNonNullElse(string(member, "membershipType"), "UNMANAGED"));
        run(() -> proxy().removeMember(realm, id, userId));
        return label(org);
    }

    /**
     * Sets the member's membership type; returns the member as {@link #members} shows it.
     *
     * @param confirm gets the organization's label when the type changes to MANAGED; it throws to refuse
     */
    public OrganizationMember setMembershipType(String realm, String organization, String userId, String userLabel,
            String membershipType, Consumer<String> confirm) {
        Map<String, Object> org = resolve(realm, organization);
        String id = string(org, "id");
        String current = string(member(realm, org, userId, userLabel), "membershipType");
        if ("MANAGED".equals(membershipType) && !"MANAGED".equals(current)) {
            confirm.accept(label(org));
        }
        run(() -> proxy().setMembershipType(realm, id, userId, "\"" + membershipType + "\""));
        return member(call(() -> proxy().member(realm, id, userId)));
    }

    /** The member's raw map; a user who is not a member fails naming them. */
    private Map<String, Object> member(String realm, Map<String, Object> org, String userId, String userLabel) {
        try {
            return call(() -> proxy().member(realm, string(org, "id"), userId));
        } catch (ToolCallException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("Keycloak returned 404")) {
                throw new ToolCallException(Character.toUpperCase(userLabel.charAt(0)) + userLabel.substring(1)
                        + " is not a member of " + label(org) + " in realm " + realm + ". Nothing was changed.");
            }
            throw e;
        }
    }

    /**
     * Links the provider when it is not linked, then sets the supplied link settings over the current ones. When the
     * settings fail on a link this call made, the link is removed again.
     */
    public OrganizationDetail link(String realm, String organization, String alias, Boolean autoMembership,
            String membershipType) {
        String id = string(resolve(realm, organization), "id");
        OrganizationDetail.IdentityProviderLink current = call(() -> proxy().identityProviders(realm, id)).stream()
                .filter(provider -> alias.equals(provider.get("alias")))
                .map(provider -> link(provider, id))
                .findFirst()
                .orElse(null);
        if (current == null) {
            run(() -> proxy().link(realm, id, alias));
        }
        if (autoMembership != null || membershipType != null) {
            Map<String, Object> settings = new LinkedHashMap<>();
            settings.put("autoMembership", autoMembership != null ? autoMembership
                    : current == null || current.autoMembership());
            settings.put("membershipType", membershipType != null ? membershipType
                    : current == null ? "UNMANAGED" : current.membershipType());
            try {
                run(() -> proxy().updateLink(realm, id, alias, settings));
            } catch (RuntimeException e) {
                if (current == null) {
                    run(() -> proxy().unlink(realm, id, alias));
                }
                throw e;
            }
        }
        return get(realm, id);
    }

    /** Unlinks the provider; returns the organization's label. */
    public String unlink(String realm, String organization, String alias) {
        Map<String, Object> org = resolve(realm, organization);
        run(() -> proxy().unlink(realm, string(org, "id"), alias));
        return label(org);
    }

    public List<OrganizationInvitation> invitations(String realm, String organization, String status, String email,
            String search, int first, int max) {
        String id = string(resolve(realm, organization), "id");
        return call(() -> proxy().invitations(realm, id, status, email.isBlank() ? null : email,
                search.isBlank() ? null : search, first, max)).stream()
                .map(OrganizationInvitation::of)
                .toList();
    }

    /**
     * Invites the email to the organization and returns the invitation Keycloak stored. Keycloak answers without a
     * body and keeps one pending invitation per email, so the invitation is read back by email.
     */
    public OrganizationInvitation invite(String realm, String organization, String email, String firstName,
            String lastName, String clientId) {
        String id = string(resolve(realm, organization), "id");
        sending(() -> run(() -> proxy().inviteUser(realm, id, email, firstName, lastName, clientId)));
        return invitationByEmail(realm, id, email.trim())
                .orElseThrow(() -> new ToolCallException("Keycloak sent the invitation to " + email
                        + " but lists none for it"));
    }

    /**
     * Resends the invitation an id or email names. Keycloak replaces it with a new one, which is read back by email.
     *
     * @return what was resent, with the new and the old id
     */
    public String resend(String realm, String organization, String invitation) {
        Map<String, Object> org = resolve(realm, organization);
        String id = string(org, "id");
        OrganizationInvitation old = invitation(realm, org, invitation);
        sending(() -> run(() -> proxy().resendInvitation(realm, id, old.id())));
        OrganizationInvitation fresh = invitationByEmail(realm, id, old.email())
                .orElseThrow(() -> new ToolCallException("Keycloak resent the invitation to " + old.email()
                        + " but lists none for it"));
        return "Resent the invitation for " + old.email() + " to " + label(org) + " in realm " + realm
                + "; the new id is " + fresh.id() + " and it expires at " + fresh.expiresAt() + ". The old id "
                + old.id() + " and its link no longer work.";
    }

    /** An invitation to revoke, with the label of its organization. */
    public record Revocation(String organizationId, String organizationLabel, OrganizationInvitation invitation) {
    }

    public Revocation revocation(String realm, String organization, String invitation) {
        Map<String, Object> org = resolve(realm, organization);
        return new Revocation(string(org, "id"), label(org), invitation(realm, org, invitation));
    }

    public void revoke(String realm, Revocation revocation) {
        run(() -> proxy().deleteInvitation(realm, revocation.organizationId(), revocation.invitation().id()));
    }

    /**
     * The invitation an id or an email names. An id is looked up first; a value that is not one of this
     * organization's invitation ids is taken as an email, matched exactly.
     */
    OrganizationInvitation invitation(String realm, Map<String, Object> org, String value) {
        String id = string(org, "id");
        if (UUID.matcher(value).matches()) {
            try {
                return OrganizationInvitation.of(call(() -> proxy().invitation(realm, id, value)));
            } catch (ToolCallException e) {
                if (e.getMessage() == null || !e.getMessage().endsWith("Invitation not found")) {
                    throw e;
                }
            }
        }
        return invitationByEmail(realm, id, value)
                .orElseThrow(() -> new ToolCallException("Invitation " + value + " not found in " + label(org)
                        + " in realm " + realm));
    }

    private Optional<OrganizationInvitation> invitationByEmail(String realm, String id, String email) {
        return call(() -> proxy().invitations(realm, id, null, email, null, 0, 1)).stream()
                .map(OrganizationInvitation::of)
                .findFirst();
    }

    /** A call that sends an invitation email; a send failure gets the SMTP hint. */
    private static void sending(Runnable action) {
        try {
            action.run();
        } catch (ToolCallException e) {
            if (e.getMessage() != null && e.getMessage().endsWith(SEND_FAILED)) {
                throw new ToolCallException(e.getMessage() + SMTP_HINT);
            }
            throw e;
        }
    }

    /** A call that answers a bare {@link Response}, failing on any status but success. */
    private static void run(Supplier<Response> action) {
        call(() -> {
            KeycloakErrors.checked(action);
            return null;
        });
    }

    /** What deleting an organization does: its members, and how many are MANAGED (at most {@link #MANAGED_CAP}). */
    public record Deletion(String id, String label, long members, int managed) {
    }

    /** One more than the MANAGED members a deletion question counts, so a full page reads "more than 500". */
    public static final int MANAGED_CAP = 501;

    public Deletion deletion(String realm, String organization) {
        Map<String, Object> org = resolve(realm, organization);
        String id = string(org, "id");
        long members = call(() -> proxy().memberCount(realm, id));
        int managed = call(() -> proxy().members(realm, id, null, "MANAGED", 0, MANAGED_CAP)).size();
        return new Deletion(id, label(org), members, managed);
    }

    public void delete(String realm, String id) {
        run(() -> proxy().delete(realm, id));
    }

    /** {@code organization <name> (<id>)}, as questions name it. */
    public static String label(Map<String, Object> org) {
        return "organization " + string(org, "name") + " (" + string(org, "id") + ")";
    }

    static void apply(Map<String, Object> org, OrganizationInput input) {
        putIfSet(org, "name", input.name());
        putIfSet(org, "description", input.description());
        putIfSet(org, "redirectUrl", input.redirectUrl());
        putIfSet(org, "enabled", input.enabled());
        if (input.attributes() != null) {
            Map<String, Object> attributes = org.get("attributes") instanceof Map<?, ?> stored
                    ? new LinkedHashMap<>(stringKeys(stored))
                    : new LinkedHashMap<>();
            attributes.putAll(input.attributes());
            org.put("attributes", attributes);
        }
        if (input.domains() != null) {
            org.put("domains", input.domains().stream().map(OrganizationService::domain).toList());
        }
    }

    private static Map<String, Object> domain(OrganizationDetail.Domain domain) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", domain.name());
        map.put("verified", domain.verified());
        map.put("autoRedirect", domain.autoRedirect());
        putIfSet(map, "identityProviderAlias", domain.identityProviderAlias());
        return map;
    }

    private static void putIfSet(Map<String, Object> map, String key, Object value) {
        if (value != null) {
            map.put(key, value);
        }
    }

    private static Map<String, Object> stringKeys(Map<?, ?> map) {
        Map<String, Object> copy = new LinkedHashMap<>();
        map.forEach((key, value) -> copy.put(key.toString(), value));
        return copy;
    }

    private static Map<String, Object> withoutNulls(Map<String, Object> map) {
        map.values().removeIf(Objects::isNull);
        return map;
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
