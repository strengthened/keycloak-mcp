package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.readTree;
import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.representations.idm.RoleRepresentation;

import com.fasterxml.jackson.databind.JsonNode;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class RoleToolsTest {

    @Inject
    Keycloak keycloak;

    String jdoeId() {
        return keycloak.realm("acme").users().searchByUsername("jdoe", true).getFirst().getId();
    }

    String createThrowawayRole() {
        RoleRepresentation role = new RoleRepresentation();
        role.setName("tmp-" + UUID.randomUUID());
        keycloak.realm("acme").roles().create(role);
        return role.getName();
    }

    boolean roleExists(String name) {
        return keycloak.realm("acme").roles().list().stream().anyMatch(role -> role.getName().equals(name));
    }

    @AfterEach
    void deleteThrowawayRoles() {
        keycloak.realm("acme").roles().list().stream()
                .filter(role -> role.getName().startsWith("tmp-"))
                .forEach(role -> keycloak.realm("acme").roles().deleteRole(role.getName()));
    }

    @Test
    void listRealmRoles() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listRealmRoles", Map.of("realm", "acme"), response -> {
                    assertFalse(response.isError(), text(response));
                    String json = text(response);
                    assertTrue(json.contains("\"name\":\"viewer\""), json);
                    assertTrue(json.contains("\"name\":\"editor\""), json);
                    assertTrue(json.contains("\"description\":\"Read-only access to ACME applications\""), json);
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void listRealmRolesSearchesNamesAndDescriptions() {
        assertEquals(List.of("viewer"), listed("listRealmRoles", Map.of("realm", "acme", "search", "VIEW")));
        assertEquals(List.of("viewer"),
                listed("listRealmRoles", Map.of("realm", "acme", "search", "read-only access to acme")));
    }

    @Test
    void listRealmRolesPages() {
        List<String> all = listed("listRealmRoles", Map.of("realm", "acme")).stream().sorted().toList();

        assertEquals(all.subList(1, all.size()), listed("listRealmRoles", Map.of("realm", "acme", "first", 1)));
        assertEquals(all.subList(0, 2), listed("listRealmRoles", Map.of("realm", "acme", "max", 2)));
        assertEquals(all.subList(1, 3), listed("listRealmRoles", Map.of("realm", "acme", "first", 1, "max", 2)));
    }

    @Test
    void listClientRolesSearchesAndPages() {
        Map<String, Object> account = Map.of("realm", "acme", "clientId", "account");
        List<String> all = listed("listClientRoles", account).stream().sorted().toList();

        assertEquals(all.subList(0, 2), listed("listClientRoles", with(account, "max", 2)));
        assertEquals(all.subList(1, all.size()), listed("listClientRoles", with(account, "first", 1)));
        assertEquals(List.of("manage-account", "manage-account-links"),
                listed("listClientRoles", with(account, "search", "manage-account")));
    }

    static Map<String, Object> with(Map<String, Object> args, String name, Object value) {
        Map<String, Object> more = new HashMap<>(args);
        more.put(name, value);
        return more;
    }

    static List<String> listed(String tool, Map<String, Object> args) {
        List<String> names = new ArrayList<>();
        McpStreamableTestClient client = McpClients.connected();
        client.when()
                .toolsCall(tool, args, response -> {
                    assertFalse(response.isError(), text(response));
                    RealmToolsTest.items(response).forEach(role -> names.add(role.get("name").asText()));
                })
                .thenAssertResults();
        client.disconnect();
        return names;
    }

    @Test
    void listRealmRolesUnknownRealm() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listRealmRoles", Map.of("realm", "nope"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("404"), text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void listClientRoles() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listClientRoles", Map.of("realm", "acme", "clientId", "reports-service"), response -> {
                    assertFalse(response.isError(), text(response));
                    List<JsonNode> listed = RealmToolsTest.items(response);
                    assertEquals(1, listed.size(), text(response));
                    JsonNode role = listed.getFirst();
                    assertEquals("report-reader", role.get("name").asText());
                    assertTrue(role.get("clientRole").asBoolean());
                    assertFalse(role.get("composite").asBoolean());
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void listClientRolesUnknownClient() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listClientRoles", Map.of("realm", "acme", "clientId", "nope"), response -> {
                    assertTrue(response.isError());
                    assertEquals("Client nope not found in realm acme", text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void createRealmRole() {
        String name = "tmp-" + UUID.randomUUID();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("createRealmRole", Map.of("realm", "acme", "name", name, "description", "Temporary"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode role = readTree(text(response));
                    assertEquals(name, role.get("name").asText());
                    assertEquals("Temporary", role.get("description").asText());
                    assertFalse(role.get("clientRole").asBoolean());
                })
                .thenAssertResults();

        client.disconnect();
        assertTrue(roleExists(name));
    }

    @Test
    void createRealmRoleDuplicate() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("createRealmRole", Map.of("realm", "acme", "name", "viewer"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("409"), text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void assignThenUnassignRealmRole() {
        String role = createThrowawayRole();
        String userId = jdoeId();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("assignRealmRole",
                        Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "role", role),
                        response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();
        client.when()
                .toolsCall("getUserRoles", Map.of("realm", "acme", "userId", userId),
                        response -> assertTrue(text(response).contains("\"" + role + "\""), text(response)))
                .thenAssertResults();
        client.when()
                .toolsCall("unassignRealmRole",
                        Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "role", role),
                        response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();
        client.when()
                .toolsCall("getUserRoles", Map.of("realm", "acme", "userId", userId),
                        response -> assertFalse(text(response).contains("\"" + role + "\""), text(response)))
                .thenAssertResults();

        client.disconnect();
    }

    /** A realm role that holds a realm role that holds the given realm-management role. */
    String createRoleCarrying(String adminRole) {
        String inner = createThrowawayRole();
        String outer = createThrowawayRole();
        var acme = keycloak.realm("acme");
        String rm = acme.clients().findByClientId("realm-management").getFirst().getId();
        acme.roles().get(inner).addComposites(List.of(acme.clients().get(rm).roles().get(adminRole).toRepresentation()));
        acme.roles().get(outer).addComposites(List.of(acme.roles().get(inner).toRepresentation()));
        return outer;
    }

    boolean holds(String userId, String role) {
        return keycloak.realm("acme").users().get(userId).roles().realmLevel().listAll().stream()
                .anyMatch(r -> r.getName().equals(role));
    }

    @Test
    void assignRoleCarryingAdminRolesNeedsConfirm() {
        String role = createRoleCarrying("manage-users");
        String userId = jdoeId();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("assignRealmRole",
                        Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "role", role), response -> {
                            assertTrue(response.isError(), text(response));
                            assertTrue(text(response).contains("manage-users"), text(response));
                            assertTrue(text(response).contains("confirm=true"), text(response));
                        })
                .thenAssertResults();
        assertFalse(holds(userId, role));

        client.when()
                .toolsCall("assignRealmRole",
                        Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "role", role, "confirm", true),
                        response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();
        assertTrue(holds(userId, role));

        client.disconnect();
    }

    @Test
    void assignRealmRoleRefusesAnotherUsersIdBeforeTheAdminCheck() {
        String role = createRoleCarrying("manage-users");
        String userId = jdoeId();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("assignRealmRole", Map.of("realm", "acme", "userId", userId, "expectedUsername", "alice", "role",
                        role), response -> {
                            assertTrue(response.isError());
                            assertEquals("User " + userId + " in realm acme is jdoe, not alice. Nothing was changed.",
                                    text(response));
                        })
                .thenAssertResults();

        client.disconnect();
        assertFalse(holds(userId, role));
    }

    @Test
    void unassignRealmRoleRefusesAnotherUsersId() {
        String role = createThrowawayRole();
        String userId = jdoeId();
        var acme = keycloak.realm("acme");
        acme.users().get(userId).roles().realmLevel().add(List.of(acme.roles().get(role).toRepresentation()));
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("unassignRealmRole", Map.of("realm", "acme", "userId", userId, "expectedUsername", "alice",
                        "role", role), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).endsWith("is jdoe, not alice. Nothing was changed."),
                                    text(response));
                        })
                .thenAssertResults();

        client.disconnect();
        assertTrue(holds(userId, role));
    }

    @Test
    void assignUnknownRealmRole() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("assignRealmRole",
                        Map.of("realm", "acme", "userId", jdoeId(), "expectedUsername", "jdoe", "role", "nope"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("404"), text(response));
                        })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void roleWritesRefuseMasterRealm() {
        String adminId = keycloak.realm("master").users().searchByUsername("admin", true).getFirst().getId();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("createRealmRole", Map.of("realm", "master", "name", "tmp-master"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("master"), text(response));
                })
                .toolsCall("unassignRealmRole",
                        Map.of("realm", "master", "userId", adminId, "expectedUsername", "admin", "role", "admin"),
                        response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("master"), text(response));
                        })
                .thenAssertResults();

        client.disconnect();
        assertTrue(keycloak.realm("master").users().get(adminId).roles().realmLevel().listAll().stream()
                .anyMatch(role -> role.getName().equals("admin")));
    }

    @Test
    void deleteRealmRoleRefusesWithoutConfirm() {
        String role = createThrowawayRole();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("deleteRealmRole", Map.of("realm", "acme", "name", role, "confirm", false), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("confirm=true"), text(response));
                })
                .thenAssertResults();

        client.disconnect();
        assertTrue(roleExists(role));
    }

    @Test
    void deleteRealmRoleWithConfirm() {
        String role = createThrowawayRole();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("deleteRealmRole", Map.of("realm", "acme", "name", role, "confirm", true), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals("Deleted realm role " + role + " in realm acme", text(response));
                })
                .thenAssertResults();

        client.disconnect();
        assertFalse(roleExists(role));
    }

    @Test
    void getRoleShowsDirectUsersAndGroups() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getRole", Map.of("realm", "acme", "name", "viewer"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode role = readTree(text(response));
                    assertEquals("viewer", role.get("name").asText());
                    assertFalse(role.get("composite").asBoolean());
                    assertTrue(role.get("clientId").isNull(), role.toString());
                    assertEquals(List.of("jdoe"), names(role.get("users"), "username"), role.toString());
                    assertEquals(List.of("/finance"), names(role.get("groups"), "path"), role.toString());
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void getRoleShowsCompositesWithClientIds() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getRole", Map.of("realm", "acme", "name", "default-roles-acme"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode role = readTree(text(response));
                    assertTrue(role.get("composite").asBoolean());
                    List<String> composites = new ArrayList<>();
                    role.get("composites").forEach(c -> composites
                            .add((c.get("clientId").isNull() ? "" : c.get("clientId").asText() + ":")
                                    + c.get("name").asText()));
                    assertTrue(composites.containsAll(List.of("offline_access", "account:manage-account")),
                            composites.toString());
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void getRolePagesHolders() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getRole", Map.of("realm", "acme", "name", "default-roles-acme", "first", 0, "max", 1),
                        response -> {
                            assertFalse(response.isError(), text(response));
                            assertEquals(1, readTree(text(response)).get("users").size(), text(response));
                        })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void getClientRole() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getRole", Map.of("realm", "acme", "clientId", "account", "name", "manage-account"),
                        response -> {
                            assertFalse(response.isError(), text(response));
                            JsonNode role = readTree(text(response));
                            assertEquals("manage-account", role.get("name").asText());
                            assertTrue(role.get("clientRole").asBoolean());
                            assertEquals("account", role.get("clientId").asText());
                            assertEquals(List.of("manage-account-links"), names(role.get("composites"), "name"),
                                    role.toString());
                            assertEquals("account", role.at("/composites/0/clientId").asText(), role.toString());
                        })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void getRoleUnknown() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getRole", Map.of("realm", "acme", "name", "nope"), response -> {
                    assertTrue(response.isError());
                    assertEquals("Role nope not found in realm acme", text(response));
                })
                .toolsCall("getRole", Map.of("realm", "acme", "clientId", "account", "name", "nope"), response -> {
                    assertTrue(response.isError());
                    assertEquals("Role nope of client account not found in realm acme", text(response));
                })
                .toolsCall("getRole", Map.of("realm", "nope", "name", "viewer"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("404"), text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void getRoleWorksOnMaster() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getRole", Map.of("realm", "master", "name", "admin"), response -> {
                    assertFalse(response.isError(), text(response));
                    assertTrue(readTree(text(response)).get("composite").asBoolean(), text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }

    static List<String> names(JsonNode array, String field) {
        List<String> names = new ArrayList<>();
        array.forEach(item -> names.add(item.get(field).asText()));
        return names;
    }
}
