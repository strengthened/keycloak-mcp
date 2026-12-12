package io.github.strengthened.keycloakmcp.model;

import java.time.Instant;

/**
 * One of a user's credentials, without its data: {@code type} is {@code password}, {@code otp},
 * {@code webauthn} and so on; {@code userLabel} is the name the user gave it, or null; {@code createdDate} is when
 * it was created.
 */
public record UserCredential(
        String id,
        String type,
        String userLabel,
        Instant createdDate) {
}
