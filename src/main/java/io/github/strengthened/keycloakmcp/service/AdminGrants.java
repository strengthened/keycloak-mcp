package io.github.strengthened.keycloakmcp.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.GroupRepresentation;
import org.keycloak.representations.idm.MappingsRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;

/**
 * Finds the roles of the {@code realm-management} client, the realm's admin rights, that a grant would carry:
 * directly or through composite roles nested to any depth.
 */
@Singleton
public class AdminGrants {

    static final String CLIENT = "realm-management";

    @Inject
    @Caller
    Keycloak keycloak;

    /**
     * The admin roles a grant carries, empty when it carries none; {@code unchecked} when Keycloak refused (403) a
     * read the check needs, so the grant may carry any.
     */
    public record Check(List<String> roles, boolean unchecked) {

        static final Check UNVERIFIABLE = new Check(List.of(), true);

        public boolean needsConfirmation() {
            return unchecked || !roles.isEmpty();
        }

        /** The sentence for the dialog and the flag refusal. */
        public String consequence() {
            return unchecked
                    ? "The server could not check whether it carries admin roles of " + CLIENT
                            + " (missing read permission)."
                    : "It carries admin roles of " + CLIENT + ": " + String.join(", ", roles) + ".";
        }
    }

    /** The admin roles that granting the realm role {@code role} carries. */
    public Check ofRealmRole(String realm, String role) {
        RealmResource resource = keycloak.realm(realm);
        return unlessForbidden(() -> adminRoles(resource, List.of(resource.roles().get(role).toRepresentation())));
    }

    /** The admin roles that granting {@code role}, a realm or client role read back from Keycloak, carries. */
    public Check ofRole(String realm, RoleRepresentation role) {
        return unlessForbidden(() -> adminRoles(keycloak.realm(realm), List.of(role)));
    }

    /**
     * The admin roles that joining the group at {@code path} carries: the roles mapped to the group and to every
     * parent group, since members inherit those too.
     */
    public Check ofGroup(String realm, String path) {
        RealmResource resource = keycloak.realm(realm);
        return unlessForbidden(() -> {
            List<RoleRepresentation> mapped = new ArrayList<>();
            GroupRepresentation group = resource.getGroupByPath(path);
            while (group != null) {
                MappingsRepresentation mappings = resource.groups().group(group.getId()).roles().getAll();
                if (mappings.getRealmMappings() != null) {
                    mapped.addAll(mappings.getRealmMappings());
                }
                if (mappings.getClientMappings() != null) {
                    mappings.getClientMappings().values().forEach(client -> mapped.addAll(client.getMappings()));
                }
                group = group.getParentId() == null ? null
                        : resource.groups().group(group.getParentId()).toRepresentation();
            }
            return adminRoles(resource, mapped);
        });
    }

    /** Runs the check; a 403 makes it {@link Check#UNVERIFIABLE}, other failures keep their messages. */
    private static Check unlessForbidden(Supplier<List<String>> roles) {
        return KeycloakErrors.call(() -> {
            try {
                return new Check(roles.get(), false);
            } catch (WebApplicationException e) {
                if (e.getResponse().getStatus() == Response.Status.FORBIDDEN.getStatusCode()) {
                    return Check.UNVERIFIABLE;
                }
                throw e;
            }
        });
    }

    /**
     * Walks the composites breadth first. An admin role counts by name and is not expanded, so the dialog names
     * {@code realm-admin} rather than the 20 roles it holds. The client is looked up only once a client role shows
     * up, so a caller who may not read clients is asked only for grants that reach one.
     */
    private List<String> adminRoles(RealmResource realm, Collection<RoleRepresentation> granted) {
        List<String> clients = null;
        Set<String> admin = new TreeSet<>();
        Set<String> seen = new HashSet<>();
        Deque<RoleRepresentation> todo = new ArrayDeque<>(granted);
        while (!todo.isEmpty()) {
            RoleRepresentation role = todo.pop();
            if (!seen.add(role.getId())) {
                continue;
            }
            if (Boolean.TRUE.equals(role.getClientRole())) {
                if (clients == null) {
                    clients = realm.clients().findByClientId(CLIENT).stream().map(c -> c.getId()).toList();
                }
                if (clients.contains(role.getContainerId())) {
                    admin.add(role.getName());
                    continue;
                }
            }
            if (Boolean.TRUE.equals(role.isComposite())) {
                todo.addAll(realm.rolesById().getRoleComposites(role.getId()));
            }
        }
        return List.copyOf(admin);
    }
}
