package io.github.strengthened.keycloakmcp.service;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.crypto.KeyUse;
import org.keycloak.representations.idm.KeysMetadataRepresentation.KeyMetadataRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;

import io.github.strengthened.keycloakmcp.model.RealmDetail;
import io.quarkiverse.mcp.server.ToolCallException;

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

    /**
     * Refuses a default signature algorithm that no active signing key of the realm has: Keycloak accepts any name and
     * then cannot sign tokens.
     */
    public void requireSigningKey(String realm, Map<String, Object> patch) {
        Object algorithm = patch.get("defaultSignatureAlgorithm");
        if (algorithm == null) {
            return;
        }
        List<String> active = KeycloakErrors.call(() -> keycloak.realm(realm).keys().getKeyMetadata()).getKeys()
                .stream()
                .filter(key -> KeyUse.SIG == key.getUse() && "ACTIVE".equals(key.getStatus()))
                .map(KeyMetadataRepresentation::getAlgorithm).distinct().sorted().toList();
        if (!active.contains(algorithm)) {
            throw new ToolCallException("Realm " + realm + " has no active signing key for " + algorithm
                    + ". Algorithms with one: " + String.join(", ", active) + ". Nothing was changed.");
        }
    }

    /** Refuses themes the server lacks and locales that do not fit, as {@link RealmThemes#check} says. */
    public void requireThemes(RealmRepresentation current, Map<String, Object> patch) {
        RealmThemes.check(KeycloakErrors.call(() -> keycloak.serverInfo().getInfo()).getThemes(), current, patch);
    }

    private RealmRepresentation read(String realm) {
        return KeycloakErrors.call(() -> keycloak.realm(realm).toRepresentation());
    }
}
