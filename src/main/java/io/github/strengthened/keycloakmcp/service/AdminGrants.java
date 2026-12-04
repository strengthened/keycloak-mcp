package io.github.strengthened.keycloakmcp.service;

import java.util.ArrayDeque;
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
