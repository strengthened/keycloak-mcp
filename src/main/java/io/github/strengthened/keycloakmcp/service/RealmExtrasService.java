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
import org.keycloak.representations.idm.RealmRepresentation;

import io.github.strengthened.keycloakmcp.model.RealmDetail;
import io.github.strengthened.keycloakmcp.model.RealmKey;
import io.quarkiverse.mcp.server.ToolCallException;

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

    /**
     * Merges the given SMTP fields into the stored ones, as {@link SmtpChanges} checks them, and sends the full map.
     * A call that changes nothing asks nothing.
     *
     * @param given field to new value, in Keycloak's names; an empty value removes an optional field
     * @param password a new password, or null to keep the stored one
     * @param confirm takes the question; it throws to refuse
     */
    public RealmDetail updateSmtp(String realm, Map<String, String> given, String password, Consumer<String> confirm) {
        RealmResource resource = keycloak.realm(realm);
        SmtpChanges changes = SmtpChanges.of(smtp(resource), given, password);
        if (!changes.isEmpty()) {
            confirm.accept(changes.question(realm));
            writeSmtp(resource, changes.body());
            changes.requireApplied(smtp(resource));
        }
        return realms.get(realm);
    }

    /**
     * Removes the SMTP settings; a realm without any asks nothing.
     *
     * @param confirm takes the question; it throws to refuse
     */
    public RealmDetail clearSmtp(String realm, Consumer<String> confirm) {
        RealmResource resource = keycloak.realm(realm);
        Map<String, String> stored = smtp(resource);
        if (!stored.isEmpty()) {
            String host = stored.get("host") == null ? "" : " (host \"" + stored.get("host") + "\")";
            confirm.accept("Remove the SMTP settings of realm " + realm + host + ": Keycloak can no longer send email"
                    + " for this realm, such as password resets and email verification. Realm-level change.");
            writeSmtp(resource, Map.of());
        }
        return realms.get(realm);
    }

    /**
     * Has Keycloak send its SMTP test email with the stored settings; Keycloak swaps the masked password for the stored
     * one. The email goes to the user this server acts as.
     */
    public String testSmtp(String realm) {
        RealmResource resource = keycloak.realm(realm);
        Map<String, String> stored = smtp(resource);
        if (stored.isEmpty()) {
            throw new ToolCallException("Realm " + realm + " has no SMTP settings; set them with updateSmtpSettings.");
        }
        try {
            KeycloakErrors.checked(() -> resource.testSMTPConnection(stored));
        } catch (ToolCallException e) {
            // Keycloak answers every failure with 500 "Failed to send email", the missing user email included
            if (e.getMessage().startsWith("Keycloak returned 500")) {
                throw new ToolCallException("Keycloak could not send the test email. Likely causes: the user this"
                        + " server acts as has no email address (the master admin and service accounts have none by"
                        + " default), the SMTP server is unreachable or refused the login or the sender, or the"
                        + " settings are incomplete. (" + e.getMessage() + ")");
            }
            throw e;
        }
        return "Keycloak sent a test email to the address of the user this server acts as.";
    }

    /** The stored settings with secrets masked; empty when none are stored. */
    private static Map<String, String> smtp(RealmResource resource) {
        Map<String, String> smtp = KeycloakErrors.call(resource::toRepresentation).getSmtpServer();
        return smtp == null ? Map.of() : smtp;
    }

    /** Sends only {@code smtpServer}: a realm update keeps every field it does not carry. */
    private static void writeSmtp(RealmResource resource, Map<String, String> smtp) {
        RealmRepresentation patch = new RealmRepresentation();
        patch.setSmtpServer(smtp);
        KeycloakErrors.run(() -> resource.update(patch));
    }
}
