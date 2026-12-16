package io.github.strengthened.keycloakmcp.model;

import java.util.List;

/** {@code domains} are the domain names only; {@link OrganizationDetail} shows their settings. */
public record OrganizationSummary(
        String id,
        String name,
        String alias,
        boolean enabled,
        List<String> domains) {
}
