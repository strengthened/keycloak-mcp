package io.github.strengthened.keycloakmcp.service;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.ComponentRepresentation;

import io.github.strengthened.keycloakmcp.model.RealmKey;

/** Realm keys, default groups and SMTP settings. */
@Singleton
public class RealmExtrasService {

    static final String KEY_PROVIDER = "org.keycloak.keys.KeyProvider";

    private static final List<String> STATUS_ORDER = List.of("ACTIVE", "PASSIVE", "DISABLED");

    @Inject
    @Caller
    Keycloak keycloak;

    /** The realm's keys by use, algorithm, status (active first) and priority (highest first). */
    public List<RealmKey> keys(String realm) {
        RealmResource resource = keycloak.realm(realm);
        Map<String, String> providers = KeycloakErrors.call(() -> resource.components().query(null, KEY_PROVIDER))
                .stream().collect(Collectors.toMap(ComponentRepresentation::getId, ComponentRepresentation::getName));
        return KeycloakErrors.call(() -> resource.keys().getKeyMetadata()).getKeys().stream()
                .map(key -> new RealmKey(key.getKid(), key.getAlgorithm(),
                        key.getUse() == null ? null : key.getUse().name(), key.getType(), key.getStatus(),
                        key.getProviderPriority(), providers.getOrDefault(key.getProviderId(), key.getProviderId()),
                        key.getValidTo() == null ? null : Instant.ofEpochMilli(key.getValidTo())))
                .sorted(Comparator.comparing(RealmKey::use, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(RealmKey::algorithm)
                        .thenComparing(key -> STATUS_ORDER.indexOf(key.status()))
                        .thenComparing(Comparator.comparingLong(RealmKey::priority).reversed()))
                .toList();
    }
}
