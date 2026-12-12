package io.github.strengthened.keycloakmcp.model;

import java.time.Instant;
import java.util.Map;

/**
 * A login (user) event. {@code time} is when it happened; {@code error} is set on the _ERROR
 * types; {@code details} holds what Keycloak adds per type, such as username, grant_type or redirect_uri.
 */
public record EventInfo(
        Instant time,
        String type,
        String clientId,
        String userId,
        String sessionId,
        String ipAddress,
        String error,
        Map<String, String> details) {
}
