package io.github.strengthened.keycloakmcp.service;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.ComponentRepresentation;
import org.keycloak.representations.idm.GroupRepresentation;

import io.github.strengthened.keycloakmcp.model.RealmDetail;
import io.github.strengthened.keycloakmcp.model.RealmKey;

/** Realm keys, default groups and SMTP settings. */
@Singleton
public class RealmExtrasService {

    static final String KEY_PROVIDER = "org.keycloak.keys.KeyProvider";

    private static final List<String> STATUS_ORDER = List.of("ACTIVE", "PASSIVE", "DISABLED");

    @Inject
    @Caller
    Keycloak keycloak;

    @Inject
    RealmService realms;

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

    /**
     * Makes the group a default group; a group that already is one asks nothing and changes nothing.
     *
     * @param confirm takes the question; it throws to refuse
     */
    public RealmDetail addDefaultGroup(String realm, String path, Consumer<String> confirm) {
        RealmResource resource = keycloak.realm(realm);
        String id = KeycloakErrors.call(() -> resource.getGroupByPath(path)).getId();
        if (!isDefault(resource, id)) {
            confirm.accept("Make group " + path + " a default group of realm " + realm
                    + ": users created from now on join it. Realm-level change.");
            KeycloakErrors.run(() -> resource.addDefaultGroup(id));
        }
        return realms.get(realm);
    }

    /**
     * Stops making the group a default group; a group that is not one asks nothing and changes nothing.
     *
     * @param confirm takes the question; it throws to refuse
     */
    public RealmDetail removeDefaultGroup(String realm, String path, Consumer<String> confirm) {
        RealmResource resource = keycloak.realm(realm);
        String id = KeycloakErrors.call(() -> resource.getGroupByPath(path)).getId();
        if (isDefault(resource, id)) {
            confirm.accept("Stop making group " + path + " a default group of realm " + realm
                    + ": users created from now on no longer join it; current members stay. Realm-level change.");
            KeycloakErrors.run(() -> resource.removeDefaultGroup(id));
        }
        return realms.get(realm);
    }

    private static boolean isDefault(RealmResource resource, String groupId) {
        return KeycloakErrors.call(resource::getDefaultGroups).stream().map(GroupRepresentation::getId)
                .anyMatch(groupId::equals);
    }
}
