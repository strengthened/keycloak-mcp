package io.github.strengthened.keycloakmcp.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.GroupResource;
import org.keycloak.admin.client.resource.GroupsResource;
import org.keycloak.admin.client.resource.RoleScopeResource;
import org.keycloak.representations.idm.GroupRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;

import io.github.strengthened.keycloakmcp.model.GroupDetail;
import io.github.strengthened.keycloakmcp.model.GroupSummary;
import io.github.strengthened.keycloakmcp.model.UserSummary;
import io.quarkiverse.mcp.server.ToolCallException;

@Singleton
public class GroupService {

    private static final int PAGE_SIZE = 100;

    @Inject
    @Caller
    Keycloak keycloak;

    @Inject
    ClientService clients;

    public List<GroupSummary> list(String realm) {
        return KeycloakErrors.call(() -> {
            GroupsResource groups = keycloak.realm(realm).groups();
            List<GroupSummary> flat = new ArrayList<>();
            collect(groups, allPages((first, max) -> groups.groups(null, first, max, true), PAGE_SIZE), flat);
            return flat;
        });
    }

    public GroupDetail get(String realm, String path) {
        return KeycloakErrors.call(() -> detail(keycloak.realm(realm).getGroupByPath(path)));
    }

    public List<UserSummary> members(String realm, String path, int first, int max) {
        String id = groupId(realm, path);
        return KeycloakErrors.call(() -> keycloak.realm(realm).groups().group(id).members(first, max, true).stream()
                .map(UserService::summary)
                .toList());
    }

    public GroupDetail create(String realm, String name, String parentPath) {
        GroupRepresentation group = new GroupRepresentation();
        group.setName(name);
        GroupsResource groups = keycloak.realm(realm).groups();
        if (parentPath == null) {
            KeycloakErrors.checked(() -> groups.add(group));
            return get(realm, "/" + name);
        }
        String parentId = groupId(realm, parentPath);
        KeycloakErrors.checked(() -> groups.group(parentId).subGroup(group));
        return get(realm, parentPath + "/" + name);
    }

    /** Renames the group and sets the supplied attribute keys, keeping the others; Keycloak needs the full body. */
    public GroupDetail update(String realm, String path, String name, Map<String, List<String>> attributes) {
        GroupResource resource = keycloak.realm(realm).groups().group(groupId(realm, path));
        GroupRepresentation group = KeycloakErrors.call(resource::toRepresentation);
        if (name != null) {
            group.setName(name);
        }
        if (attributes != null) {
            Map<String, List<String>> merged = new HashMap<>(group.getAttributes() == null ? Map.of()
                    : group.getAttributes());
            merged.putAll(attributes);
            group.setAttributes(merged);
        }
        KeycloakErrors.run(() -> resource.update(group));
        return reread(realm, group.getId());
    }

    /** Refuses a destination inside the group's own subtree, which Keycloak answers with a 500. */
    public static void checkMove(String path, String parentPath) {
        if (parentPath != null && (parentPath.equals(path) || parentPath.startsWith(path + "/"))) {
            throw new ToolCallException("Group " + path + " cannot move under itself or its own subgroup "
                    + parentPath + ". Nothing was changed.");
        }
    }

    /** Moves the group with its subgroups and members under {@code parentPath}, or to the top level when null. */
    public GroupDetail move(String realm, String path, String parentPath) {
        checkMove(path, parentPath);
        GroupsResource groups = keycloak.realm(realm).groups();
        GroupRepresentation group = KeycloakErrors.call(() -> groups.group(groupId(realm, path)).toRepresentation());
        if (parentPath == null) {
            KeycloakErrors.checked(() -> groups.add(group));
        } else {
            String parentId = groupId(realm, parentPath);
            KeycloakErrors.checked(() -> groups.group(parentId).subGroup(group));
        }
        return reread(realm, group.getId());
    }

    /** Maps a role read back with {@link RoleService#find}; a mapped role stays as it is. */
    public GroupDetail assignRole(String realm, String path, RoleRepresentation role, String roleClientId) {
        KeycloakErrors.run(() -> mappings(realm, path, roleClientId).add(List.of(role)));
        return get(realm, path);
    }

    /** Keycloak answers the removal of a role that is not mapped with 204, so the mapping is looked up first. */
    public GroupDetail unassignRole(String realm, String path, String role, String roleClientId) {
        RoleScopeResource mappings = mappings(realm, path, roleClientId);
        RoleRepresentation mapped = KeycloakErrors.call(() -> mappings.listAll().stream()
                .filter(r -> r.getName().equals(role))
                .findFirst()
                .orElseThrow(() -> new ToolCallException("Role " + RoleService.label(role, roleClientId)
                        + " is not mapped to group " + path + " in realm " + realm + ". Nothing was changed.")));
        KeycloakErrors.run(() -> mappings.remove(List.of(mapped)));
        return get(realm, path);
    }

    private RoleScopeResource mappings(String realm, String path, String roleClientId) {
        var roles = keycloak.realm(realm).groups().group(groupId(realm, path)).roles();
        return roleClientId == null ? roles.realmLevel() : roles.clientLevel(clients.find(realm, roleClientId).getId());
    }

    private GroupDetail reread(String realm, String id) {
        return get(realm, KeycloakErrors.call(() -> keycloak.realm(realm).groups().group(id).toRepresentation())
                .getPath());
    }

    public void addMember(String realm, String userId, String path) {
        String id = groupId(realm, path);
        KeycloakErrors.run(() -> keycloak.realm(realm).users().get(userId).joinGroup(id));
    }

    public void removeMember(String realm, String userId, String path) {
        String id = groupId(realm, path);
        KeycloakErrors.run(() -> keycloak.realm(realm).users().get(userId).leaveGroup(id));
    }

    public void delete(String realm, String path) {
        String id = groupId(realm, path);
        KeycloakErrors.run(() -> keycloak.realm(realm).groups().group(id).remove());
    }

    private String groupId(String realm, String path) {
        return KeycloakErrors.call(() -> keycloak.realm(realm).getGroupByPath(path).getId());
    }

    /** Keycloak returns subgroups lazily, so the tree is walked one level at a time. */
    private static void collect(GroupsResource groups, List<GroupRepresentation> level, List<GroupSummary> flat) {
        for (GroupRepresentation group : level) {
            flat.add(summary(group));
            if (count(group) > 0) {
                collect(groups, allPages((first, max) -> groups.group(group.getId()).getSubGroups(first, max, true),
                        PAGE_SIZE), flat);
            }
        }
    }

    /** Calls {@code fetch(first, max)} page by page until a page comes back short. */
    static <T> List<T> allPages(BiFunction<Integer, Integer, List<T>> fetch, int pageSize) {
        List<T> all = new ArrayList<>();
        List<T> page;
        do {
            page = fetch.apply(all.size(), pageSize);
            all.addAll(page);
        } while (page.size() == pageSize);
        return all;
    }

    static GroupSummary summary(GroupRepresentation group) {
        return new GroupSummary(group.getId(), group.getName(), group.getPath(), group.getSubGroupCount());
    }

    static GroupDetail detail(GroupRepresentation group) {
        return new GroupDetail(
                group.getId(),
                group.getName(),
                group.getPath(),
                count(group),
                group.getAttributes() == null ? Map.of() : group.getAttributes(),
                group.getRealmRoles() == null ? List.of() : group.getRealmRoles(),
                group.getClientRoles() == null ? Map.of() : group.getClientRoles());
    }

    private static long count(GroupRepresentation group) {
        return group.getSubGroupCount() == null ? 0 : group.getSubGroupCount();
    }
}
