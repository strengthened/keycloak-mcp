package io.github.strengthened.keycloakmcp.model;

import java.util.List;
import java.util.Map;

/** Every role a user or a group has, with where each comes from; {@code clientRoles} is keyed by clientId. */
public record EffectiveRoles(List<Role> realmRoles, Map<String, List<Role>> clientRoles) {

    /**
     * {@code direct} means mapped to the user, or to the group asked about, itself. {@code groups} are the paths of the
     * groups that map the role; for a group, of its parent groups. {@code containedIn} are the effective roles that
     * contain it directly.
     */
    public record Role(String name, boolean direct, List<String> groups, List<String> containedIn) {
    }
}
