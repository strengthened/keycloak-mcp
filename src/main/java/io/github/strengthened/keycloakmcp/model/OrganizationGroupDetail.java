package io.github.strengthened.keycloakmcp.model;

import java.util.List;
import java.util.Map;

/**
 * An organization group; {@code path} starts at the organization, for example {@code /eng/backend}. Role mappings are
 * left out: Keycloak 26.8.4 grants them to nobody.
 */
public record OrganizationGroupDetail(
        String id,
        String name,
        String path,
        String description,
        long subGroupCount,
        Map<String, List<String>> attributes) {
}
