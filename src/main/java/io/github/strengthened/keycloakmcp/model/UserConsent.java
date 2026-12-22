package io.github.strengthened.keycloakmcp.model;

import java.time.Instant;
import java.util.List;

/**
 * What a user granted a client. {@code offlineAccess} says that the client holds offline tokens; a client with only
 * those has no granted scopes and no dates.
 */
public record UserConsent(
        String clientId,
        List<String> grantedClientScopes,
        Instant createdDate,
        Instant lastUpdatedDate,
        boolean offlineAccess) {
}
