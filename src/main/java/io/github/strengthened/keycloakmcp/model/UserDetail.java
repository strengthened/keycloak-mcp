package io.github.strengthened.keycloakmcp.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** {@code createdTimestamp} is when the user was created. */
public record UserDetail(
        String id,
        String username,
        String email,
        String firstName,
        String lastName,
        boolean enabled,
        boolean emailVerified,
        Instant createdTimestamp,
        Map<String, List<String>> attributes,
        List<String> requiredActions) {
}
