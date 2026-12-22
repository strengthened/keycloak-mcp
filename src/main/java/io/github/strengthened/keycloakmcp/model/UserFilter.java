package io.github.strengthened.keycloakmcp.model;

import java.util.Map;

/** The filters of a user search or count; a null field does not filter. */
public record UserFilter(
        String search,
        String username,
        String email,
        String firstName,
        String lastName,
        Boolean exact,
        Boolean enabled,
        Boolean emailVerified,
        Map<String, String> attributes,
        String idpAlias,
        String idpUserId,
        String createdAfter,
        String createdBefore) {
}
