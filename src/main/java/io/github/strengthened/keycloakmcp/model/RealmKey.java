package io.github.strengthened.keycloakmcp.model;

import java.time.Instant;

/**
 * One key of a realm. {@code status} is ACTIVE (signs or encrypts), PASSIVE (only verifies or decrypts) or DISABLED;
 * {@code provider} is the name of the key provider that holds it; {@code validTo} is null for keys without expiry.
 */
public record RealmKey(String kid, String algorithm, String use, String type, String status, long priority,
        String provider, Instant validTo) {
}
