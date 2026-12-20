package io.github.strengthened.keycloakmcp.model;

import java.time.Instant;
import java.util.Map;

/** An organization invitation; {@code status} is PENDING or EXPIRED, which Keycloak computes from the expiry. */
public record OrganizationInvitation(
        String id,
        String email,
        String firstName,
        String lastName,
        String status,
        Instant sentAt,
        Instant expiresAt) {

    /** Parses Keycloak's invitation representation, whose times are epoch seconds. */
    public static OrganizationInvitation of(Map<String, Object> map) {
        return new OrganizationInvitation(string(map, "id"), string(map, "email"), string(map, "firstName"),
                string(map, "lastName"), string(map, "status"), seconds(map, "sentDate"), seconds(map, "expiresAt"));
    }

    private static String string(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? null : value.toString();
    }

    private static Instant seconds(Map<String, Object> map, String key) {
        return map.get(key) instanceof Number number ? Instant.ofEpochSecond(number.longValue()) : null;
    }
}
