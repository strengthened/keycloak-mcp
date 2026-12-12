package io.github.strengthened.keycloakmcp.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.WebApplicationException;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.representations.idm.AdminEventRepresentation;
import org.keycloak.representations.idm.AuthDetailsRepresentation;
import org.keycloak.representations.idm.RealmEventsConfigRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.info.ServerInfoRepresentation;

import io.github.strengthened.keycloakmcp.model.AdminEventInfo;
import io.github.strengthened.keycloakmcp.model.EventInfo;
import io.github.strengthened.keycloakmcp.model.EventKind;
import io.github.strengthened.keycloakmcp.model.EventSettings;
import io.github.strengthened.keycloakmcp.model.EventSettingsInput;
import io.quarkiverse.mcp.server.ToolCallException;

@Singleton
public class EventService {

    /** The realm attribute that holds the admin event expiry in seconds. */
    static final String EXPIRY = "adminEventsExpiration";

    @Inject
    @Caller
    Keycloak keycloak;

    @Inject
    ClientService clients;

    public RealmEventsConfigRepresentation settings(String realm) {
        return KeycloakErrors.call(() -> keycloak.realm(realm).getRealmEventsConfig());
    }

    /** The settings with the admin event expiry, which Keycloak keeps as a realm attribute. */
    public EventSettings show(String realm) {
        RealmEventsConfigRepresentation settings = settings(realm);
        return new EventSettings(settings.isEventsEnabled(), settings.getEventsExpiration(),
                settings.getEventsListeners(), settings.getEnabledEventTypes(), settings.isAdminEventsEnabled(),
                settings.isAdminEventsDetailsEnabled(), RealmService.adminEventsExpiration(attributes(realm)));
    }

    /**
     * Changes only the given settings. Names are checked against the server first, because Keycloak stores unknown
     * event types and rejects an unknown listener without naming it.
     *
     * @param adminEventsExpiration seconds to keep admin events, 0 to keep them forever, null to leave as is
     * @param confirm takes what the change stops or deletes, when it does; it throws to refuse
     * @return the settings read back
     */
    public EventSettings updateSettings(String realm, EventSettingsInput change, Long adminEventsExpiration,
            Consumer<String> confirm) {
        RealmEventsConfigRepresentation current = settings(realm);
        Map<String, String> attributes = attributes(realm);
        Long currentExpiry = RealmService.adminEventsExpiration(attributes);
        ServerInfoRepresentation info = serverInfo();
        known("event type", change.enabledEventTypes(), info.getEnums().get("eventType"));
        known("event listener", change.eventsListeners(),
                info.getProviders().get("eventsListener").getProviders().keySet());
        List<String> stops = stops(current, change);
        List<String> consequences = new ArrayList<>(stops);
        expiryConsequence(currentExpiry, adminEventsExpiration).ifPresent(consequences::add);
        if (!consequences.isEmpty()) {
            confirm.accept("This change to the event settings of realm " + realm + " " + String.join(", ", consequences)
                    + (stops.isEmpty() ? "." : "; events from then on are not recorded."));
        }
        KeycloakErrors.run(() -> keycloak.realm(realm).updateRealmEventsConfig(body(current, change)));
        if (adminEventsExpiration != null && !adminEventsExpiration.equals(currentExpiry == null ? 0L : currentExpiry)) {
            // A realm PUT replaces the whole attribute map, so the map read above goes back with one key changed
            Map<String, String> updated = new HashMap<>(attributes);
            if (adminEventsExpiration == 0) {
                updated.remove(EXPIRY);
            } else {
                updated.put(EXPIRY, adminEventsExpiration.toString());
            }
            RealmRepresentation body = new RealmRepresentation();
            body.setAttributes(updated);
            KeycloakErrors.run(() -> keycloak.realm(realm).update(body));
        }
        return show(realm);
    }

    /** Setting or lowering the admin event expiry deletes older admin events; raising or removing it does not. */
    static Optional<String> expiryConsequence(Long current, Long wanted) {
        long now = current == null ? 0 : current;
        if (wanted == null || wanted == 0 || wanted == now || now != 0 && wanted > now) {
            return Optional.empty();
        }
        return Optional.of(now == 0 ? "makes admin events expire after " + wanted + " s, so older admin events are deleted"
                : "shortens the admin event expiry from " + now + " s to " + wanted
                        + " s, so older admin events are deleted");
    }

    private Map<String, String> attributes(String realm) {
        Map<String, String> attributes = KeycloakErrors.call(() -> keycloak.realm(realm).toRepresentation())
                .getAttributes();
        return attributes == null ? Map.of() : attributes;
    }

    /**
     * Login events, newest first. Types are checked against the server first, because Keycloak answers an unknown type
     * with a 500.
     */
    public List<EventInfo> list(String realm, List<String> types, String clientId, String userId, String ipAddress,
            String dateFrom, String dateTo, int first, int max) {
        known("event type", types, serverInfo().getEnums().get("eventType"));
        return KeycloakErrors.call(() -> keycloak.realm(realm)
                .getEvents(types, clientId, userId, dateFrom, dateTo, ipAddress, first, max, null).stream()
                .map(e -> new EventInfo(Instant.ofEpochMilli(e.getTime()), e.getType(), e.getClientId(), e.getUserId(),
                        e.getSessionId(),
                        e.getIpAddress(), e.getError(), e.getDetails()))
                .toList());
    }

    /**
     * Admin events, newest first. Keycloak filters who acted by ids only, so {@code authRealm} (a realm name) and
     * {@code authClientId} (a clientId in that realm) are resolved first; results show them by name again.
     */
    public List<AdminEventInfo> listAdmin(String realm, List<String> operationTypes, List<String> resourceTypes,
            String resourcePath, String authRealm, String authClientId, String authUserId, String authIpAddress,
            String dateFrom, String dateTo, int first, int max, boolean withRepresentation) {
        if (authClientId != null && authRealm == null) {
            throw new ToolCallException("authClientId needs authRealm, the realm the client belongs to"
                    + " (master for an admin signed in to master).");
        }
        ServerInfoRepresentation info = serverInfo();
        known("operation type", operationTypes, info.getEnums().get("operationType"));
        known("resource type", resourceTypes, info.getEnums().get("resourceType"));
        Map<String, String> realmNames = KeycloakErrors.call(() -> keycloak.realms().findAll()).stream()
                .collect(Collectors.toMap(RealmRepresentation::getId, RealmRepresentation::getRealm));
        String authRealmId = authRealm == null ? null
                : realmNames.entrySet().stream().filter(e -> e.getValue().equals(authRealm)).map(Map.Entry::getKey)
                        .findFirst().orElseThrow(() -> new ToolCallException("Realm " + authRealm + " not found"));
        String authClientUuid = authClientId == null ? null : clients.find(authRealm, authClientId).getId();
        Map<String, String> clientIds = new HashMap<>();
        BiFunction<String, String, String> clientIdOf = (realmName, uuid) -> clientIds
                .computeIfAbsent(realmName + "/" + uuid, key -> clientId(realmName, uuid));
        return KeycloakErrors.call(() -> keycloak.realm(realm)
                .getAdminEvents(operationTypes, authRealmId, authClientUuid, authUserId, authIpAddress, resourcePath,
                        resourceTypes, dateFrom, dateTo, first, max, null)
                .stream()
                .map(e -> adminInfo(e, realmNames, clientIdOf, withRepresentation))
                .toList());
    }

    /** The clientId of a client UUID, or the UUID when the client no longer exists. */
    private String clientId(String realm, String uuid) {
        try {
            return keycloak.realm(realm).clients().get(uuid).toRepresentation().getClientId();
        } catch (WebApplicationException e) {
            if (e.getResponse().getStatus() == 404) {
                return uuid;
            }
            throw e;
        }
    }

    /**
     * Shows who acted by realm name and clientId; a realm id missing from {@code realmNames} shows as is, with its
     * client UUID.
     */
    static AdminEventInfo adminInfo(AdminEventRepresentation event, Map<String, String> realmNames,
            BiFunction<String, String, String> clientIdOf, boolean withRepresentation) {
        AuthDetailsRepresentation auth = event.getAuthDetails();
        String realmName = realmNames.get(auth.getRealmId());
        String clientId = realmName != null && auth.getClientId() != null
                ? clientIdOf.apply(realmName, auth.getClientId())
                : auth.getClientId();
        return new AdminEventInfo(Instant.ofEpochMilli(event.getTime()), event.getOperationType(), event.getResourceType(),
                event.getResourcePath(), realmName != null ? realmName : auth.getRealmId(), clientId, auth.getUserId(),
                auth.getIpAddress(), event.getError(), withRepresentation ? event.getRepresentation() : null);
    }

    /**
     * Deletes every stored event of one kind in the realm. The settings read first make an unknown realm fail before
     * the question.
     *
     * @param confirm takes the question; it throws to refuse
     * @return what was deleted
     */
    public String clear(String realm, EventKind kind, Consumer<String> confirm) {
        settings(realm);
        String what = (kind == EventKind.LOGIN ? "login" : "admin") + " events";
        confirm.accept("Delete all stored " + what + " in realm " + realm + "? This cannot be undone.");
        KeycloakErrors.run(() -> {
            if (kind == EventKind.LOGIN) {
                keycloak.realm(realm).clearEvents();
            } else {
                keycloak.realm(realm).clearAdminEvents();
            }
        });
        return "Deleted all stored " + what + " in realm " + realm + ".";
    }

    private ServerInfoRepresentation serverInfo() {
        return KeycloakErrors.call(() -> keycloak.serverInfo().getInfo());
    }

    private static void known(String what, List<String> names, Collection<String> known) {
        if (names == null) {
            return;
        }
        List<String> unknown = names.stream().filter(name -> !known.contains(name)).toList();
        if (!unknown.isEmpty()) {
            throw new ToolCallException("Unknown " + what + (unknown.size() == 1 ? "" : "s") + ": "
                    + String.join(", ", unknown) + ".");
        }
    }

    /**
     * The PUT body: Keycloak resets {@code eventsEnabled} and {@code eventsExpiration} when they are missing, so those
     * two fall back to the current settings; it keeps every other setting sent as null.
     */
    static RealmEventsConfigRepresentation body(RealmEventsConfigRepresentation current, EventSettingsInput change) {
        RealmEventsConfigRepresentation body = new RealmEventsConfigRepresentation();
        body.setEventsEnabled(change.eventsEnabled() != null ? change.eventsEnabled() : current.isEventsEnabled());
        body.setEventsExpiration(
                change.eventsExpiration() != null ? change.eventsExpiration() : current.getEventsExpiration());
        body.setEventsListeners(change.eventsListeners());
        body.setEnabledEventTypes(change.enabledEventTypes());
        body.setAdminEventsEnabled(change.adminEventsEnabled());
        body.setAdminEventsDetailsEnabled(change.adminEventsDetailsEnabled());
        return body;
    }

    /** What the change stops recording; empty when it stops nothing. */
    static List<String> stops(RealmEventsConfigRepresentation current, EventSettingsInput change) {
        List<String> stops = new ArrayList<>();
        if (current.isEventsEnabled() && Boolean.FALSE.equals(change.eventsEnabled())) {
            stops.add("turns login events off");
        }
        if (Boolean.TRUE.equals(current.isAdminEventsEnabled()) && Boolean.FALSE.equals(change.adminEventsEnabled())) {
            stops.add("turns admin events off");
        }
        if (change.eventsListeners() != null && current.getEventsListeners() != null) {
            current.getEventsListeners().stream().filter(listener -> !change.eventsListeners().contains(listener))
                    .forEach(listener -> stops.add("removes the listener " + listener));
        }
        return stops;
    }
}
