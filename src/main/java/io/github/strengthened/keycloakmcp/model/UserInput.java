package io.github.strengthened.keycloakmcp.model;

import java.util.List;
import java.util.Map;

/**
 * Profile fields for creating or updating a user. A null field is left unchanged; supplied attributes are merged
 * key by key, supplied required actions replace the list. {@code username} renames on update only.
 */
public record UserInput(
        String username,
        String email,
        String firstName,
        String lastName,
        Boolean enabled,
        Boolean emailVerified,
        List<String> requiredActions,
        Map<String, List<String>> attributes) {
}
