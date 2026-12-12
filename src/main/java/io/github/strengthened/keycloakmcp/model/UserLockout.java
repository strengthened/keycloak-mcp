package io.github.strengthened.keycloakmcp.model;

/**
 * A user's brute-force status. {@code bruteForceProtected} is the realm's setting: without it the counters stay at
 * zero. {@code lockedOut} is true while Keycloak refuses the user's logins; {@code lockedUntil} (epoch ms) is when a
 * temporary lockout ends, null when the user is not locked out or stays locked until an admin clears it.
 * {@code lastFailure} (epoch ms) and {@code lastIpFailure} are null before the first failure.
 */
public record UserLockout(
        boolean bruteForceProtected,
        boolean lockedOut,
        int numFailures,
        int numTemporaryLockouts,
        Long lastFailure,
        String lastIpFailure,
        Long lockedUntil) {
}
