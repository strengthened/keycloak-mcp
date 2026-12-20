package io.github.strengthened.keycloakmcp.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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
