package io.github.strengthened.keycloakmcp.model;

import java.time.Instant;
import java.util.List;

/**
 * A user session. {@code start} and {@code lastAccess} are when it began and was last used;
 * {@code clientIds} names the clients the session covers.
 */
public record SessionInfo(
        String id,
        SessionType type,
        String username,
        String userId,
        String ipAddress,
        Instant start,
        Instant lastAccess,
        boolean rememberMe,
        List<String> clientIds) {
}
