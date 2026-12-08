package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.AdminEventRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/** The realm settings tools in flag mode, each test in its own throwaway realm. */
@QuarkusTest
class RealmSettingsToolsTest {

    static final ObjectMapper JSON = new ObjectMapper();

    @Inject
    Keycloak keycloak;

    String realm;

    @BeforeEach
    void createRealm() {
        RealmRepresentation created = new RealmRepresentation();
        created.setRealm("tmp-rs-" + UUID.randomUUID());
        created.setEnabled(true);
        created.setDisplayName("Before");
        created.setAdminEventsEnabled(true);
        keycloak.realms().create(created);
        realm = created.getRealm();
    }

    @AfterEach
    void deleteRealms() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith("tmp-rs-"))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
    }

    RealmResource kc() {
        return keycloak.realm(realm);
    }

    RealmRepresentation current() {
        return kc().toRepresentation();
    }

    /** Admin events that changed the realm itself. */
    List<AdminEventRepresentation> realmUpdates() {
        return kc().getAdminEvents().stream()
                .filter(e -> "REALM".equals(e.getResourceType()) && "UPDATE".equals(e.getOperationType())).toList();
    }

    Map<String, Object> args(Object... pairs) {
        Map<String, Object> args = new HashMap<>(Map.of("realm", realm));
        for (int i = 0; i < pairs.length; i += 2) {
            args.put((String) pairs[i], pairs[i + 1]);
        }
        return args;
    }

    static void call(String tool, Map<String, Object> args, Consumer<ToolResponse> check) {
        McpStreamableTestClient client = McpClients.connected();
        client.when().toolsCall(tool, args, check).thenAssertResults();
        client.disconnect();
    }

    static JsonNode json(ToolResponse response) {
        try {
            return JSON.readTree(text(response));
        } catch (Exception e) {
            throw new AssertionError(text(response), e);
        }
    }

    static Consumer<ToolResponse> ok(Consumer<JsonNode> check) {
        return response -> {
            assertFalse(response.isError(), text(response));
            check.accept(json(response));
        };
    }

    static Consumer<ToolResponse> error(String... parts) {
        return response -> {
            assertTrue(response.isError(), text(response));
            for (String part : parts) {
                assertTrue(text(response).contains(part), part + " missing in: " + text(response));
            }
        };
    }

    @Test
    void updateRealmGeneralChangesTheGivenSettings() {
        call("updateRealmGeneral", args("displayName", "After", "displayNameHtml", "<b>After</b>", "sslRequired", "ALL",
                "userManagedAccessAllowed", true, "organizationsEnabled", true, "confirm", true), ok(realm -> {
                    JsonNode general = realm.get("general");
                    assertEquals("After", general.get("displayName").asText(), general.toString());
                    assertEquals("<b>After</b>", general.get("displayNameHtml").asText());
                    assertEquals("all", general.get("sslRequired").asText());
                    assertTrue(general.get("userManagedAccessAllowed").asBoolean());
                    assertTrue(general.get("organizationsEnabled").asBoolean());
                    assertTrue(general.get("enabled").asBoolean(), "an argument not given keeps its value");
                }));

        RealmRepresentation after = current();
        assertEquals("After", after.getDisplayName());
        assertEquals("all", after.getSslRequired());
        assertEquals(realm, after.getRealm());
    }

    @Test
    void updateRealmGeneralCanDisableTheRealm() {
        call("updateRealmGeneral", args("enabled", false, "confirm", true),
                ok(realm -> assertFalse(realm.at("/general/enabled").asBoolean(), realm.toString())));

        assertFalse(current().isEnabled());
    }

    @Test
    void noChangeAsksNothingAndWritesNothing() {
        call("updateRealmGeneral", args("displayName", "Before", "enabled", true, "sslRequired", "EXTERNAL"),
                ok(realm -> assertEquals("Before", realm.at("/general/displayName").asText(), realm.toString())));

        assertEquals(List.of(), realmUpdates());
    }

    @Test
    void withoutConfirmTheRefusalListsTheChangesAndNothingChanges() {
        call("updateRealmGeneral", args("displayName", "After", "enabled", false),
                error("Change realm " + realm + ": displayName \"Before\" → \"After\"; enabled true → false.",
                        "Realm-level change.", "Call again with confirm=true to proceed."));

        assertEquals("Before", current().getDisplayName());
        assertTrue(current().isEnabled());
        assertEquals(List.of(), realmUpdates());
    }

    @Test
    void masterIsRefused() {
        call("updateRealmGeneral", Map.of("realm", "master", "displayName", "x", "confirm", true), error("master"));

        assertFalse("x".equals(keycloak.realm("master").toRepresentation().getDisplayName()));
    }

    @Test
    void unknownRealmFails() {
        call("updateRealmGeneral", Map.of("realm", "tmp-rs-none", "displayName", "x", "confirm", true), error("404"));
    }

    @Test
    void sslRequiredTakesOnlyKnownValues() {
        call("updateRealmGeneral", args("sslRequired", "bogus", "confirm", true), response -> assertTrue(response.isError()));

        assertEquals("external", current().getSslRequired());
    }
}
