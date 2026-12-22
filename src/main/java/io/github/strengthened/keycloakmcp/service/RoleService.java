package io.github.strengthened.keycloakmcp.service;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RoleResource;
import org.keycloak.admin.client.resource.RolesResource;
import org.keycloak.representations.idm.RoleRepresentation;

import io.github.strengthened.keycloakmcp.model.RoleDetail;
import io.github.strengthened.keycloakmcp.model.RoleSummary;
import io.github.strengthened.keycloakmcp.model.UpdatedRole;
import io.quarkiverse.mcp.server.ToolCallException;

@Singleton
public class RoleService {

    /** Clients Keycloak creates in every realm; their roles are Keycloak's own and stay as they are. */
    static final Set<String> BUILT_IN_CLIENTS = Set.of("realm-management", "account", "broker", "admin-cli");

    /** Realm roles Keycloak creates in every realm, besides {@code default-roles-<realm>}. */
    static final Set<String> BUILT_IN_ROLES = Set.of("offline_access", "uma_authorization");

    /** Description of the {@code attributes} argument of the role update tools. */
    public static final String ATTRIBUTES_ARG = "Attributes to set, each a list of values, e.g."
            + " {\"cost-center\": [\"FIN-01\"]}. Supplied keys replace those keys and keep the others; an empty list"
            + " removes a key";

    private static final int MAX_ATTRIBUTE_LENGTH = 255;

    @Inject
    @Caller
    Keycloak keycloak;

    @Inject
    ClientService clients;

    public List<RoleSummary> listRealmRoles(String realm, String search, int first, Integer max) {
        return KeycloakErrors.call(() -> summaries(page(keycloak.realm(realm).roles(), search, first, max)));
    }

    public List<RoleSummary> listClientRoles(String realm, String clientId, String search, int first, Integer max) {
        String id = clients.find(realm, clientId).getId();
        return KeycloakErrors.call(
                () -> summaries(page(keycloak.realm(realm).clients().get(id).roles(), search, first, max)));
    }

    /** Every role when nothing narrows the list; Keycloak ignores {@code first} or {@code max} sent alone. */
    private static List<RoleRepresentation> page(RolesResource roles, String search, int first, Integer max) {
        if (search == null && first == 0 && max == null) {
            return roles.list();
        }
        return roles.list(search == null ? "" : search, first, max == null ? Integer.MAX_VALUE : max);
    }

    /** {@code clientId} null means a realm role. Users and groups that hold the role directly, one page of each. */
    public RoleDetail get(String realm, String clientId, String name, int first, int max) {
        RolesResource roles = clientId == null ? keycloak.realm(realm).roles()
                : keycloak.realm(realm).clients().get(clients.find(realm, clientId).getId()).roles();
        return KeycloakErrors.call(() -> {
            // search first, so an unknown role gets a message while an unknown realm keeps Keycloak's 404
            if (roles.list(name, true).stream().noneMatch(role -> role.getName().equals(name))) {
                throw new ToolCallException("Role " + name + (clientId == null ? "" : " of client " + clientId)
                        + " not found in realm " + realm);
            }
            RoleResource role = roles.get(name);
            RoleRepresentation representation = role.toRepresentation();
            Map<String, String> clientIds = new HashMap<>();
            List<RoleDetail.Composite> composites = role.getRoleComposites().stream()
                    .map(c -> new RoleDetail.Composite(c.getName(), Boolean.TRUE.equals(c.getClientRole())
                            ? clientIds.computeIfAbsent(c.getContainerId(),
                                    id -> keycloak.realm(realm).clients().get(id).toRepresentation().getClientId())
                            : null))
                    .sorted(Comparator.comparing((RoleDetail.Composite c) -> c.clientId() == null ? "" : c.clientId())
                            .thenComparing(RoleDetail.Composite::name))
                    .toList();
            return new RoleDetail(
                    representation.getId(),
                    representation.getName(),
                    representation.getDescription(),
                    Boolean.TRUE.equals(representation.isComposite()),
                    Boolean.TRUE.equals(representation.getClientRole()),
                    clientId,
                    attributes(representation),
                    composites,
                    role.getUserMembers(true, first, max).stream().map(UserService::summary).toList(),
                    role.getRoleGroupMembers(first, max).stream().map(GroupService::summary).toList());
        });
    }

    public RoleSummary createRealmRole(String realm, String name, String description) {
        RoleRepresentation role = new RoleRepresentation();
        role.setName(name);
        role.setDescription(description);
        return KeycloakErrors.call(() -> {
            keycloak.realm(realm).roles().create(role);
            return summary(keycloak.realm(realm).roles().get(name).toRepresentation());
        });
    }

    public void assignRealmRole(String realm, String userId, String role) {
        KeycloakErrors.run(() -> keycloak.realm(realm).users().get(userId).roles().realmLevel()
                .add(List.of(realmRole(realm, role))));
    }

    public void unassignRealmRole(String realm, String userId, String role) {
        KeycloakErrors.run(() -> keycloak.realm(realm).users().get(userId).roles().realmLevel()
                .remove(List.of(realmRole(realm, role))));
    }

    public void deleteRealmRole(String realm, String name) {
        KeycloakErrors.run(() -> keycloak.realm(realm).roles().deleteRole(name));
    }

    /**
     * The stored realm role, or the role of client {@code roleClientId}; mapping and composite calls need it in the body,
     * since a name alone gives a 404 or a 500.
     */
    public RoleRepresentation find(String realm, String name, String roleClientId) {
        RolesResource roles = roleClientId == null ? keycloak.realm(realm).roles()
                : keycloak.realm(realm).clients().get(clients.find(realm, roleClientId).getId()).roles();
        return KeycloakErrors.call(() -> roles.list(name, true).stream()
                .filter(role -> role.getName().equals(name))
                .findFirst()
                .orElseThrow(() -> new ToolCallException("Role " + label(name, roleClientId) + " not found in realm "
                        + realm)));
    }

    /**
     * Renames the role, sets its description or sets attributes, sending the stored role back, since Keycloak replaces
     * a left-out description with null and a given attribute map replaces all attributes. Supplied keys replace those
     * keys, and an empty list removes its key, which Keycloak does not store. Renaming a built-in realm role is refused.
     */
    public UpdatedRole update(String realm, String name, String roleClientId, String newName, String description,
            Map<String, List<String>> attributes) {
        if (attributes != null) {
            checkAttributes(attributes);
        }
        RoleRepresentation found = find(realm, name, roleClientId);
        if (newName != null && !newName.equals(name) && roleClientId == null && isBuiltIn(realm, name)) {
            throw new ToolCallException("Role " + name + " is built into Keycloak and cannot be renamed. Nothing was"
                    + " changed.");
        }
        var byId = keycloak.realm(realm).rolesById();
        return KeycloakErrors.call(() -> {
            RoleRepresentation role = byId.getRole(found.getId());
            if (newName != null) {
                role.setName(newName);
            }
            if (description != null) {
                role.setDescription(description);
            }
            if (attributes != null) {
                Map<String, List<String>> merged = new HashMap<>(attributes(role));
                merged.putAll(attributes);
                role.setAttributes(merged);
            }
            byId.updateRole(role.getId(), role);
            RoleRepresentation updated = byId.getRole(role.getId());
            return new UpdatedRole(updated.getId(), updated.getName(), updated.getDescription(),
                    Boolean.TRUE.equals(updated.isComposite()), Boolean.TRUE.equals(updated.getClientRole()),
                    attributes(updated));
        });
    }

    /** Keycloak stores keys and values of at most 255 characters and answers a longer one with a bare 500. */
    private static void checkAttributes(Map<String, List<String>> attributes) {
        attributes.forEach((key, values) -> {
            if (key.isBlank()) {
                throw new ToolCallException("An attribute name cannot be blank. Nothing was changed.");
            }
            if (values == null || values.stream().anyMatch(Objects::isNull)) {
                throw new ToolCallException("Attribute " + key + " and its values cannot be null; send an empty list"
                        + " to remove it. Nothing was changed.");
            }
            if (key.length() > MAX_ATTRIBUTE_LENGTH
                    || values.stream().anyMatch(value -> value.length() > MAX_ATTRIBUTE_LENGTH)) {
                throw new ToolCallException("Attribute names and values take at most " + MAX_ATTRIBUTE_LENGTH
                        + " characters. Nothing was changed.");
            }
        });
    }

    private static Map<String, List<String>> attributes(RoleRepresentation role) {
        return role.getAttributes() == null ? Map.of() : role.getAttributes();
    }

    private static boolean isBuiltIn(String realm, String name) {
        return BUILT_IN_ROLES.contains(name) || name.equals("default-roles-" + realm.toLowerCase(Locale.ROOT));
    }

    /**
     * Refuses a composite that is the role itself or already contains it, since Keycloak accepts both and a cycle
     * makes every role in it hold the others.
     */
    public void checkComposite(String realm, RoleRepresentation role, String roleClientId, RoleRepresentation composite,
            String compositeClientId) {
        if (contains(realm, composite, role.getId())) {
            throw new ToolCallException("Adding " + label(composite.getName(), compositeClientId) + " to "
                    + label(role.getName(), roleClientId) + " would make " + label(role.getName(), roleClientId)
                    + " contain itself. Nothing was changed.");
        }
    }

    /** Whether {@code from} is the role with {@code id} or holds it through composites at any depth. */
    private boolean contains(String realm, RoleRepresentation from, String id) {
        var byId = keycloak.realm(realm).rolesById();
        return KeycloakErrors.call(() -> {
            Set<String> seen = new HashSet<>();
            Deque<RoleRepresentation> todo = new ArrayDeque<>(List.of(from));
            while (!todo.isEmpty()) {
                RoleRepresentation next = todo.pop();
                if (next.getId().equals(id)) {
                    return true;
                }
                if (seen.add(next.getId()) && Boolean.TRUE.equals(next.isComposite())) {
                    todo.addAll(byId.getRoleComposites(next.getId()));
                }
            }
            return false;
        });
    }

    public void addComposite(String realm, RoleRepresentation role, RoleRepresentation composite) {
        KeycloakErrors.run(() -> keycloak.realm(realm).rolesById().addComposites(role.getId(), List.of(composite)));
    }

    /** Keycloak answers the removal of a role that is not contained with 204, so the composite is looked up first. */
    public void removeComposite(String realm, String role, String roleClientId, String composite,
            String compositeClientId) {
        RoleRepresentation found = find(realm, role, roleClientId);
        var byId = keycloak.realm(realm).rolesById();
        String containerId = compositeClientId == null ? null : clients.find(realm, compositeClientId).getId();
        RoleRepresentation contained = KeycloakErrors.call(() -> byId.getRoleComposites(found.getId()).stream()
                .filter(r -> r.getName().equals(composite) && (containerId == null ? !Boolean.TRUE.equals(r.getClientRole())
                        : containerId.equals(r.getContainerId())))
                .findFirst()
                .orElseThrow(() -> new ToolCallException("Role " + label(role, roleClientId) + " does not contain "
                        + label(composite, compositeClientId) + ". Nothing was changed.")));
        KeycloakErrors.run(() -> byId.deleteComposites(found.getId(), List.of(contained)));
    }

    /** Refuses role writes on the clients Keycloak creates in every realm. */
    public static void checkWritableClient(String clientId) {
        if (BUILT_IN_CLIENTS.contains(clientId)) {
            throw new ToolCallException("Client " + clientId + " is built into Keycloak; its roles cannot change."
                    + " Nothing was changed.");
        }
    }

    public RoleSummary createClientRole(String realm, String clientId, String name, String description) {
        checkWritableClient(clientId);
        RoleRepresentation role = new RoleRepresentation();
        role.setName(name);
        role.setDescription(description);
        var roles = keycloak.realm(realm).clients().get(clients.find(realm, clientId).getId()).roles();
        return KeycloakErrors.call(() -> {
            roles.create(role);
            return summary(roles.get(name).toRepresentation());
        });
    }

    public void deleteClientRole(String realm, String clientId, String name) {
        checkWritableClient(clientId);
        RoleRepresentation found = find(realm, name, clientId);
        KeycloakErrors.run(() -> keycloak.realm(realm).rolesById().deleteRole(found.getId()));
    }

    public void assignClientRole(String realm, String userId, String clientId, RoleRepresentation role) {
        String id = clients.find(realm, clientId).getId();
        KeycloakErrors.run(() -> keycloak.realm(realm).users().get(userId).roles().clientLevel(id).add(List.of(role)));
    }

    /** Keycloak answers the removal of a role the user does not hold with 204, so the mapping is looked up first. */
    public void unassignClientRole(String realm, String userId, String username, String clientId, String role) {
        var mappings = keycloak.realm(realm).users().get(userId).roles()
                .clientLevel(clients.find(realm, clientId).getId());
        RoleRepresentation held = KeycloakErrors.call(() -> mappings.listAll().stream()
                .filter(r -> r.getName().equals(role))
                .findFirst()
                .orElseThrow(() -> new ToolCallException("User " + username + " does not hold role "
                        + label(role, clientId) + " directly. Nothing was changed.")));
        KeycloakErrors.run(() -> mappings.remove(List.of(held)));
    }

    /** "r1", or "read of client api" for a client role. */
    public static String label(String name, String roleClientId) {
        return roleClientId == null ? name : name + " of client " + roleClientId;
    }

    private RoleRepresentation realmRole(String realm, String name) {
        return keycloak.realm(realm).roles().get(name).toRepresentation();
    }

    private static List<RoleSummary> summaries(List<RoleRepresentation> roles) {
        return roles.stream().map(RoleService::summary).toList();
    }

    static RoleSummary summary(RoleRepresentation role) {
        return new RoleSummary(role.getId(), role.getName(), role.getDescription(), Boolean.TRUE.equals(role.isComposite()),
                Boolean.TRUE.equals(role.getClientRole()));
    }
}
