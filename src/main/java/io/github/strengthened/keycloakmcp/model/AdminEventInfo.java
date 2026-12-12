package io.github.strengthened.keycloakmcp.model;

import java.time.Instant;

/**
 * An admin event. {@code time} is when it happened. {@code authRealm}, {@code authClientId},
 * {@code authUserId} and {@code authIpAddress} say who acted; realm and client show by name, or by id when the name
 * no longer resolves. {@code representation} is the JSON sent, when asked for and recorded.
 */
public record AdminEventInfo(
        Instant time,
        String operationType,
        String resourceType,
        String resourcePath,
        String authRealm,
        String authClientId,
        String authUserId,
        String authIpAddress,
        String error,
        String representation) {
}
