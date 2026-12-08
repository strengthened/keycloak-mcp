package io.github.strengthened.keycloakmcp.service;

import java.util.Map;
import java.util.function.Consumer;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.representations.idm.RealmRepresentation;

import io.github.strengthened.keycloakmcp.model.RealmDetail;

/** Changes realm settings: check, ask {@code old → new}, send only the changed fields, read back. */
@Singleton
public class RealmSettingsService {

    /** Checks a patch against the current realm before anything is asked or sent; throws to refuse. */
    @FunctionalInterface
    public interface Check {
        void check(RealmRepresentation current, Map<String, Object> patch);
    }

    public static final Check NO_CHECK = (current, patch) -> {
    };

    @Inject
    @Caller
    Keycloak keycloak;

    @Inject
    RealmService realms;

    /**
     * Applies the patch's changed fields. A patch that changes nothing asks nothing and sends nothing.
     *
     * @param patch realm representation JSON field to new value; null values are not given
     * @param confirm takes the question; it throws to refuse
     * @return the realm as getRealm shows it
     */
    public RealmDetail update(String realm, Map<String, Object> patch, Check check, Consumer<String> confirm) {
        RealmRepresentation current = read(realm);
        check.check(current, patch);
        RealmChanges changes = RealmChanges.of(current, patch);
        if (!changes.isEmpty()) {
            confirm.accept(changes.question(realm));
            KeycloakErrors.run(() -> keycloak.realm(realm).update(changes.body()));
            changes.requireApplied(read(realm));
        }
        return realms.get(realm);
    }

    private RealmRepresentation read(String realm) {
        return KeycloakErrors.call(() -> keycloak.realm(realm).toRepresentation());
    }
}
