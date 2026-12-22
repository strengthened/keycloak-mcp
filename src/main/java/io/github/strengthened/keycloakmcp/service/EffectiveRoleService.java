package io.github.strengthened.keycloakmcp.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.GroupRepresentation;
import org.keycloak.representations.idm.MappingsRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;

import io.github.strengthened.keycloakmcp.model.EffectiveRoles;
import io.quarkiverse.mcp.server.ToolCallException;

/**
 * Computes effective roles as Keycloak does (direct mappings, the mappings of each group and its parent groups, then
 * composites), keeping where each role comes from. Keycloak's composite endpoints name no source, answer for one client
 * at a time, and leave the parent groups out of a group's client roles.
 */
@Singleton
public class EffectiveRoleService {

    @Inject
    @Caller
    Keycloak keycloak;

    public EffectiveRoles ofUser(String realm, String userId) {
        RealmResource resource = keycloak.realm(realm);
        return KeycloakErrors.call(() -> {
            var user = resource.users().get(userId);
            Walk walk = new Walk(resource);
            walk.seed(user.roles().getAll(), null);
            Set<String> seen = new HashSet<>();
            for (GroupRepresentation joined : user.groups()) {
                GroupRepresentation group = joined;
                while (group != null && seen.add(group.getId())) {
                    walk.seed(resource.groups().group(group.getId()).roles().getAll(), group.getPath());
                    group = parent(resource, group);
                }
            }
            return walk.result(user.roles().realmLevel().listEffective());
        });
    }

    /** The group's own mappings count as direct; its parents' carry their path. */
    public EffectiveRoles ofGroup(String realm, String path) {
        RealmResource resource = keycloak.realm(realm);
        return KeycloakErrors.call(() -> {
            GroupRepresentation group = resource.getGroupByPath(path);
            var roles = resource.groups().group(group.getId()).roles();
            Walk walk = new Walk(resource);
            walk.seed(roles.getAll(), null);
            for (GroupRepresentation up = parent(resource, group); up != null; up = parent(resource, up)) {
                walk.seed(resource.groups().group(up.getId()).roles().getAll(), up.getPath());
            }
            return walk.result(roles.realmLevel().listEffective());
        });
    }

    private static GroupRepresentation parent(RealmResource realm, GroupRepresentation group) {
        return group.getParentId() == null ? null : realm.groups().group(group.getParentId()).toRepresentation();
    }

    /** An effective role and its sources. */
    private static final class Found {

        final RoleRepresentation role;
        boolean direct;
        final Set<String> groups = new TreeSet<>();
        final Set<String> containers = new HashSet<>();

        Found(RoleRepresentation role) {
            this.role = role;
        }
    }

    private static final class Walk {

        private final RealmResource realm;
        private final Map<String, Found> found = new LinkedHashMap<>();
        private final Deque<String> todo = new ArrayDeque<>();
        private final Map<String, String> clientIds = new HashMap<>();

        Walk(RealmResource realm) {
            this.realm = realm;
        }

        /** Adds the mappings of the subject itself when {@code group} is null, else of the group at that path. */
        void seed(MappingsRepresentation mappings, String group) {
            List<RoleRepresentation> mapped = new ArrayList<>();
            if (mappings.getRealmMappings() != null) {
                mapped.addAll(mappings.getRealmMappings());
            }
            if (mappings.getClientMappings() != null) {
                mappings.getClientMappings().values().forEach(client -> {
                    client.getMappings().forEach(role -> clientIds.put(role.getContainerId(), client.getClient()));
                    mapped.addAll(client.getMappings());
                });
            }
            for (RoleRepresentation role : mapped) {
                Found entry = found(role);
                if (group == null) {
                    entry.direct = true;
                } else {
                    entry.groups.add(group);
                }
            }
        }

        private Found found(RoleRepresentation role) {
            return found.computeIfAbsent(role.getId(), id -> {
                todo.add(id);
                return new Found(role);
            });
        }

        /**
         * Follows composites, each role once, so cycles end. {@code effective} is Keycloak's own list of effective
         * realm roles, which it does not filter by what the caller may view, while it filters the mappings.
         */
        EffectiveRoles result(List<RoleRepresentation> effective) {
            while (!todo.isEmpty()) {
                Found next = found.get(todo.pop());
                if (Boolean.TRUE.equals(next.role.isComposite())) {
                    for (RoleRepresentation child : realm.rolesById().getRoleComposites(next.role.getId())) {
                        found(child).containers.add(next.role.getId());
                    }
                }
            }
            List<String> missing = effective.stream()
                    .filter(role -> !found.containsKey(role.getId()))
                    .map(RoleRepresentation::getName)
                    .sorted()
                    .toList();
            if (!missing.isEmpty()) {
                throw new ToolCallException("Cannot list the effective roles: this account does not see every role"
                        + " mapping (it lacks " + String.join(", ", missing)
                        + "). It needs view-realm and view-clients of realm-management.");
            }
            List<EffectiveRoles.Role> realmRoles = new ArrayList<>();
            Map<String, List<EffectiveRoles.Role>> clientRoles = new TreeMap<>();
            for (Found entry : found.values()) {
                List<EffectiveRoles.Role> target = Boolean.TRUE.equals(entry.role.getClientRole())
                        ? clientRoles.computeIfAbsent(clientId(entry.role), id -> new ArrayList<>())
                        : realmRoles;
                target.add(new EffectiveRoles.Role(entry.role.getName(), entry.direct, List.copyOf(entry.groups),
                        entry.containers.stream().map(id -> label(found.get(id).role)).sorted().toList()));
            }
            Comparator<EffectiveRoles.Role> byName = Comparator.comparing(EffectiveRoles.Role::name);
            realmRoles.sort(byName);
            clientRoles.values().forEach(roles -> roles.sort(byName));
            return new EffectiveRoles(realmRoles, clientRoles);
        }

        private String label(RoleRepresentation role) {
            return RoleService.label(role.getName(), Boolean.TRUE.equals(role.getClientRole()) ? clientId(role) : null);
        }

        private String clientId(RoleRepresentation role) {
            return clientIds.computeIfAbsent(role.getContainerId(),
                    id -> realm.clients().get(id).toRepresentation().getClientId());
        }
    }
}
