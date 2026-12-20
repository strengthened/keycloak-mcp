package io.github.strengthened.keycloakmcp.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.OrganizationGroupsResource;
import org.keycloak.representations.idm.GroupRepresentation;
import org.keycloak.representations.idm.MemberRepresentation;

import io.github.strengthened.keycloakmcp.model.GroupSummary;
import io.github.strengthened.keycloakmcp.model.OrganizationGroupDetail;
import io.github.strengthened.keycloakmcp.model.OrganizationMember;
import io.quarkiverse.mcp.server.ToolCallException;

/**
 * Organization groups through the admin client, whose {@link GroupRepresentation} carries every field Keycloak 26.8
 * sends. Realm group endpoints refuse these groups, and their paths start at the organization.
 */
@Singleton
public class OrganizationGroupService {

    private static final int PAGE_SIZE = 100;
    /** Members counted for the delete question; reaching it reads as "more than" one less. */
    public static final int MEMBER_CAP = 501;

    @Inject
    @Caller
    Keycloak keycloak;

    @Inject
    OrganizationService organizations;

    /** The groups of the organization an id or exact name names, and its label for messages. */
    record Org(String label, OrganizationGroupsResource groups) {
    }

    Org org(String realm, String organization) {
        Map<String, Object> org = organizations.resolve(realm, organization);
        return new Org(OrganizationService.label(org),
                keycloak.realm(realm).organizations().get(OrganizationService.string(org, "id")).groups());
    }

    /** Every group, parents before their subgroups; Keycloak's list ignores populateHierarchy, so each level is read. */
    public List<GroupSummary> list(String realm, String organization) {
        Org org = org(realm, organization);
        List<GroupSummary> flat = new ArrayList<>();
        collect(org.groups(), OrganizationService.call(() -> GroupService.allPages(
                (first, max) -> org.groups().getAll(null, null, null, first, max, true, false), PAGE_SIZE)), flat);
        return flat;
    }

    private static void collect(OrganizationGroupsResource groups, List<GroupRepresentation> level,
            List<GroupSummary> flat) {
        for (GroupRepresentation group : level) {
            List<GroupRepresentation> children = OrganizationService.call(() -> GroupService.allPages(
                    (first, max) -> groups.group(group.getId()).getSubGroups(null, null, first, max), PAGE_SIZE));
            flat.add(new GroupSummary(group.getId(), group.getName(), group.getPath(), (long) children.size()));
            collect(groups, children, flat);
        }
    }

    public OrganizationGroupDetail get(String realm, String organization, String path) {
        Org org = org(realm, organization);
        return detail(full(org, find(org, path).getId()));
    }

    public List<OrganizationMember> members(String realm, String organization, String path, int first, int max) {
        Org org = org(realm, organization);
        String id = find(org, path).getId();
        return OrganizationService.call(() -> org.groups().group(id).getMembers(first, max, true)).stream()
                .map(OrganizationGroupService::member)
                .toList();
    }

    /** Creates a group at the top level, or under {@code parentPath}; returns it as {@link #get} does. */
    public OrganizationGroupDetail create(String realm, String organization, String name, String parentPath) {
        Org org = org(realm, organization);
        GroupRepresentation group = new GroupRepresentation();
        group.setName(name);
        String id = parentPath == null
                ? OrganizationService.call(() -> KeycloakErrors.createdId(() -> org.groups().addTopLevelGroup(group)))
                : createSubGroup(org, find(org, parentPath).getId(), group);
        return detail(full(org, id));
    }

    private static String createSubGroup(Org org, String parentId, GroupRepresentation group) {
        return OrganizationService
                .call(() -> KeycloakErrors.createdId(() -> org.groups().group(parentId).addSubGroup(group)));
    }

    /**
     * Renames the group and sets the supplied attribute keys, keeping the others. Keycloak's PUT clears a description
     * the body leaves out, so the full group read back is sent.
     */
    public OrganizationGroupDetail update(String realm, String organization, String path, String name,
            Map<String, List<String>> attributes) {
        Org org = org(realm, organization);
        GroupRepresentation group = full(org, find(org, path).getId());
        if (name != null) {
            group.setName(name);
        }
        if (attributes != null) {
            Map<String, List<String>> merged = new HashMap<>(group.getAttributes() == null ? Map.of()
                    : group.getAttributes());
            merged.putAll(attributes);
            group.setAttributes(merged);
        }
        try {
            OrganizationService.call(() -> {
                KeycloakErrors.checked(() -> org.groups().group(group.getId()).update(group));
                return null;
            });
        } catch (ToolCallException e) {
            // Keycloak answers a rename onto a sibling's name with a generic "Duplicate resource error"
            if (name != null && e.getMessage() != null && e.getMessage().startsWith("Keycloak returned 409")) {
                throw new ToolCallException("A sibling of " + path + " is already named " + name
                        + ". Nothing was changed.");
            }
            throw e;
        }
        return detail(full(org, group.getId()));
    }

    /**
     * Moves the group, with its subgroups and members, under {@code parentPath}, or to the top level when null.
     *
     * @param confirm gets the organization's label once both paths resolve; it throws to refuse
     */
    public OrganizationGroupDetail move(String realm, String organization, String path, String parentPath,
            Consumer<String> confirm) {
        GroupService.checkMove(path, parentPath);
        Org org = org(realm, organization);
        GroupRepresentation group = full(org, find(org, path).getId());
        String parentId = parentPath == null ? null : find(org, parentPath).getId();
        confirm.accept(org.label());
        OrganizationService.call(() -> {
            KeycloakErrors.checked(() -> parentId == null ? org.groups().addTopLevelGroup(group)
                    : org.groups().group(parentId).addSubGroup(group));
            return null;
        });
        return detail(full(org, group.getId()));
    }

    /** What deleting a group takes: its direct subgroups (deleted with it) and direct members (they stay users). */
    public record Deletion(String label, String groupId, long subGroups, int members, OrganizationGroupsResource groups) {
    }

    public Deletion deletion(String realm, String organization, String path) {
        Org org = org(realm, organization);
        GroupRepresentation group = full(org, find(org, path).getId());
        int members = OrganizationService.call(() -> org.groups().group(group.getId()).getMembers(0, MEMBER_CAP, true))
                .size();
        return new Deletion(org.label(), group.getId(), group.getSubGroupCount() == null ? 0 : group.getSubGroupCount(),
                members, org.groups());
    }

    public void delete(Deletion deletion) {
        OrganizationService.call(() -> {
            deletion.groups().group(deletion.groupId()).delete();
            return null;
        });
    }

    /** Adds an organization member to the group; returns the organization's label. */
    public String addMember(String realm, String organization, String path, String userId) {
        Org org = org(realm, organization);
        String id = find(org, path).getId();
        OrganizationService.call(() -> {
            org.groups().group(id).addMember(userId);
            return null;
        });
        return org.label();
    }

    /** Removes the user from the group, not from the organization; returns the organization's label. */
    public String removeMember(String realm, String organization, String path, String userId) {
        Org org = org(realm, organization);
        String id = find(org, path).getId();
        OrganizationService.call(() -> {
            org.groups().group(id).removeMember(userId);
            return null;
        });
        return org.label();
    }

    /** The group at {@code path}, in brief; the only place that says a path is unknown. */
    GroupRepresentation find(Org org, String path) {
        try {
            return OrganizationService.call(() -> org.groups().getGroupByPath(path, false));
        } catch (ToolCallException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("Keycloak returned 404")) {
                throw new ToolCallException("Group " + path + " not found in " + org.label());
            }
            throw e;
        }
    }

    /** The group with attributes and subgroup count, which the path lookup leaves out. */
    static GroupRepresentation full(Org org, String id) {
        return OrganizationService.call(() -> org.groups().group(id).toRepresentation(true));
    }

    static OrganizationGroupDetail detail(GroupRepresentation group) {
        return new OrganizationGroupDetail(group.getId(), group.getName(), group.getPath(), group.getDescription(),
                group.getSubGroupCount() == null ? 0 : group.getSubGroupCount(),
                group.getAttributes() == null ? Map.of() : group.getAttributes());
    }

    static OrganizationMember member(MemberRepresentation member) {
        return new OrganizationMember(member.getId(), member.getUsername(), member.getEmail(), member.getFirstName(),
                member.getLastName(), Boolean.TRUE.equals(member.isEnabled()),
                member.getMembershipType() == null ? null : member.getMembershipType().name());
    }
}
