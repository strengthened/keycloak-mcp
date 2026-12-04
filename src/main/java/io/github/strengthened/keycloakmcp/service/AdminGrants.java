package io.github.strengthened.keycloakmcp.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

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

    /** The admin roles a grant carries; empty when it carries none. */
    public record Check(List<String> roles) {

        public boolean needsConfirmation() {
            return !roles.isEmpty();
        }

        /** The sentence for the dialog and the flag refusal. */
        public String consequence() {
            return "It carries admin roles of " + CLIENT + ": " + String.join(", ", roles) + ".";
        }
    }

    /** The admin roles that granting the realm role {@code role} carries. */
    public Check ofRealmRole(String realm, String role) {
        return KeycloakErrors.call(() -> {
            RealmResource resource = keycloak.realm(realm);
            return new Check(adminRoles(resource, List.of(resource.roles().get(role).toRepresentation())));
        });
    }

    /**
     * The admin roles that joining the group at {@code path} carries: the roles mapped to the group and to every
     * parent group, since members inherit those too.
     */
    public Check ofGroup(String realm, String path) {
        return KeycloakErrors.call(() -> {
            RealmResource resource = keycloak.realm(realm);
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
            return new Check(adminRoles(resource, mapped));
        });
    }

    /**
     * Walks the composites breadth first. An admin role counts by name and is not expanded, so the dialog names
     * {@code realm-admin} rather than the 20 roles it holds.
     */
    private List<String> adminRoles(RealmResource realm, Collection<RoleRepresentation> granted) {
        List<String> clients = realm.clients().findByClientId(CLIENT).stream().map(c -> c.getId()).toList();
        Set<String> admin = new TreeSet<>();
        Set<String> seen = new HashSet<>();
        Deque<RoleRepresentation> todo = new ArrayDeque<>(granted);
        while (!todo.isEmpty()) {
            RoleRepresentation role = todo.pop();
            if (!seen.add(role.getId())) {
                continue;
            }
            if (clients.contains(role.getContainerId())) {
                admin.add(role.getName());
            } else if (Boolean.TRUE.equals(role.isComposite())) {
                todo.addAll(realm.rolesById().getRoleComposites(role.getId()));
            }
        }
        return List.copyOf(admin);
    }
}
