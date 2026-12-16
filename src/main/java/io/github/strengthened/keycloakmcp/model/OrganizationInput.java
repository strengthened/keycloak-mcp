package io.github.strengthened.keycloakmcp.model;

import java.util.List;
import java.util.Map;

/**
 * The fields a create or update sets; null leaves a field as it is (on create: Keycloak's default). {@code domains}
 * replaces every domain; {@code attributes} replaces the supplied keys and keeps the others.
 */
public record OrganizationInput(
        String name,
        String alias,
        String description,
        String redirectUrl,
        Boolean enabled,
        Map<String, List<String>> attributes,
        List<OrganizationDetail.Domain> domains) {
}
