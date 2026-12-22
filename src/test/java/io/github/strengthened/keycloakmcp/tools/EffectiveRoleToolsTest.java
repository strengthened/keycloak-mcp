package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.UserHelpdeskToolsTest.call;
import static io.github.strengthened.keycloakmcp.tools.UserHelpdeskToolsTest.error;
import static io.github.strengthened.keycloakmcp.tools.UserHelpdeskToolsTest.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.GroupRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;
import org.keycloak.representations.idm.RolesRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import com.fasterxml.jackson.databind.JsonNode;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Effective roles in a throwaway realm: alice holds `direct` and `bundle` and is in /p/c. `bundle` contains
 * `nested-realm` and `read` of api, which contains `deep` of other. /p maps `parent-realm`, `nested-realm` and
 * `parent-client` of api; /p/c maps `child-realm` and `child-client` of api.
 */
@QuarkusTest
class EffectiveRoleToolsTest {

    static final String PREFIX = "tmp-er-";

    @Inject
    Keycloak keycloak;

    String realm;
    String alice;

    @BeforeEach
    void createRealm() {
        RealmRepresentation created = new RealmRepresentation();
        created.setRealm(PREFIX + UUID.randomUUID());
        created.setEnabled(true);
        RolesRepresentation roles = new RolesRepresentation();
        roles.setRealm(List.of(role("direct"), role("bundle"), role("nested-realm"), role("parent-realm"),
                role("child-realm"), role("unused")));
        roles.setClient(Map.of("api", List.of(role("read"), role("parent-client"), role("child-client")), "other",
                List.of(role("deep"))));
        created.setRoles(roles);
        created.setClients(List.of(ClientMapperToolsTest.client("api", "openid-connect", false, true),
                ClientMapperToolsTest.client("other", "openid-connect", false, true)));
        GroupRepresentation parent = GroupsRolesToolsTest.group("p");
        parent.setSubGroups(List.of(GroupsRolesToolsTest.group("c")));
        created.setGroups(List.of(parent));
        UserRepresentation user = UserHelpdeskToolsTest.user("alice", "alice@example.org", "alice");
        user.setGroups(List.of("/p/c"));
        created.setUsers(List.of(user));
        keycloak.realms().create(created);
        realm = created.getRealm();
        alice = kc().users().search("alice", true).getFirst().getId();

        kc().roles().get("bundle").addComposites(List.of(realmRole("nested-realm"), clientRole("api", "read")));
        kc().rolesById().addComposites(clientRole("api", "read").getId(), List.of(clientRole("other", "deep")));
        kc().users().get(alice).roles().realmLevel().add(List.of(realmRole("direct"), realmRole("bundle")));
        map("/p", List.of("parent-realm", "nested-realm"), "parent-client");
        map("/p/c", List.of("child-realm"), "child-client");
    }

    @AfterEach
    void deleteRealms() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith(PREFIX))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
    }

    static RoleRepresentation role(String name) {
        return ClientMapperToolsTest.role(name);
    }

    RealmResource kc() {
        return keycloak.realm(realm);
    }

    String uuid(String clientId) {
        return kc().clients().findByClientId(clientId).getFirst().getId();
    }

    RoleRepresentation realmRole(String name) {
        return kc().roles().get(name).toRepresentation();
    }

    RoleRepresentation clientRole(String clientId, String name) {
        return kc().clients().get(uuid(clientId)).roles().get(name).toRepresentation();
    }

    void map(String path, List<String> realmRoles, String apiRole) {
        var mappings = kc().groups().group(kc().getGroupByPath(path).getId()).roles();
        mappings.realmLevel().add(realmRoles.stream().map(this::realmRole).toList());
        mappings.clientLevel(uuid("api")).add(List.of(clientRole("api", apiRole)));
    }

    /** Role name to "direct|groups|containedIn", for compact assertions. */
    static Map<String, String> sources(JsonNode roles) {
        Map<String, String> sources = new TreeMap<>();
        roles.forEach(role -> sources.put(role.get("name").asText(), role.get("direct").asBoolean() + "|"
                + strings(role.get("groups")) + "|" + strings(role.get("containedIn"))));
        return sources;
    }

    static String strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asText()));
        return String.join(",", values);
    }

    static List<String> sortedNames(List<RoleRepresentation> roles) {
        return roles.stream().map(RoleRepresentation::getName).sorted().toList();
    }

    Map<String, Object> user() {
        return Map.of("realm", realm, "userId", alice);
    }

    @Test
    void namesTheSourcesOfAUsersRoles() {
        call("getUserEffectiveRoles", user(), ok(result -> {
            Map<String, String> realmRoles = sources(result.get("realmRoles"));
            assertEquals("true||", realmRoles.get("direct"), realmRoles.toString());
            assertEquals("true||", realmRoles.get("bundle"));
            assertEquals("false|/p|bundle", realmRoles.get("nested-realm"));
            assertEquals("false|/p|", realmRoles.get("parent-realm"));
            assertEquals("false|/p/c|", realmRoles.get("child-realm"));
            assertEquals(sortedNames(kc().users().get(alice).roles().realmLevel().listEffective()),
                    List.copyOf(realmRoles.keySet()));
            assertEquals(Map.of("child-client", "false|/p/c|", "parent-client", "false|/p|", "read", "false||bundle"),
                    sources(result.at("/clientRoles/api")));
            assertEquals(Map.of("deep", "false||read of client api"), sources(result.at("/clientRoles/other")));
            for (String clientId : List.of("api", "other")) {
                assertEquals(sortedNames(kc().users().get(alice).roles().clientLevel(uuid(clientId)).listEffective()),
                        sources(result.at("/clientRoles/" + clientId)).keySet().stream().collect(Collectors.toList()));
            }
        }));
    }

    @Test
    void aCompositeCycleEnds() {
        kc().roles().get("nested-realm").addComposites(List.of(realmRole("bundle")));

        call("getUserEffectiveRoles", user(), ok(result -> assertEquals("true||nested-realm",
                sources(result.get("realmRoles")).get("bundle"), result.toString())));
    }

    @Test
    void failsWhenTheCallerDoesNotSeeEveryMapping() {
        asCallerWith(List.of("view-users"), client -> client.when()
                .toolsCall("getUserEffectiveRoles", user(), error(
                        "Cannot list the effective roles: this account does not see every role mapping",
                        "bundle", "view-realm and view-clients"))
                .toolsCall("getGroupEffectiveRoles", Map.of("realm", realm, "path", "/p/c"), error(
                        "does not see every role mapping", "child-realm"))
                .thenAssertResults());
    }

    /** The known limit: Keycloak filters client mappings and composites, and offers no unfiltered list of them. */
    @Test
    void leavesOutClientRolesWithoutViewClients() {
        asCallerWith(List.of("view-users", "view-realm"), client -> client.when()
                .toolsCall("getUserEffectiveRoles", user(), ok(result -> {
                    assertEquals(List.of("bundle", "child-realm", "direct", "nested-realm", "parent-realm"),
                            List.copyOf(sources(result.get("realmRoles")).keySet()));
                    assertEquals(0, result.get("clientRoles").size(), result.toString());
                }))
                .toolsCall("getGroupEffectiveRoles", Map.of("realm", realm, "path", "/p/c"), ok(result -> {
                    assertEquals(List.of("child-realm", "nested-realm", "parent-realm"),
                            List.copyOf(sources(result.get("realmRoles")).keySet()));
                    assertEquals(0, result.get("clientRoles").size(), result.toString());
                }))
                .thenAssertResults());
    }

    /** Runs {@code calls} as a new master user who holds only these admin roles on the throwaway realm. */
    void asCallerWith(List<String> adminRoles, Consumer<McpStreamableTestClient> calls) {
        String username = PREFIX + "viewer-" + UUID.randomUUID();
        RealmResource master = keycloak.realm("master");
        String id = CreatedResponseUtil.getCreatedId(
                master.users().create(UserHelpdeskToolsTest.user(username, username + "@example.org", username)));
        try {
            master.users().get(id).roles().realmLevel()
                    .add(List.of(master.roles().get("mcp-admin").toRepresentation()));
            String management = master.clients().findByClientId(realm + "-realm").getFirst().getId();
            master.users().get(id).roles().clientLevel(management).add(adminRoles.stream()
                    .map(name -> master.clients().get(management).roles().get(name).toRepresentation())
                    .toList());
            McpStreamableTestClient client = McpClients.connected(username);
            calls.accept(client);
            client.disconnect();
        } finally {
            master.users().get(id).remove();
        }
    }

    @Test
    void aSubgroupInheritsItsParentsRealmAndClientRoles() {
        kc().roles().get("parent-realm").addComposites(List.of(clientRole("other", "deep")));

        call("getGroupEffectiveRoles", Map.of("realm", realm, "path", "/p/c"), ok(result -> {
            assertEquals(Map.of("child-realm", "true||", "nested-realm", "false|/p|", "parent-realm", "false|/p|"),
                    sources(result.get("realmRoles")));
            assertEquals(Map.of("child-client", "true||", "parent-client", "false|/p|"),
                    sources(result.at("/clientRoles/api")));
            assertEquals(Map.of("deep", "false||parent-realm"), sources(result.at("/clientRoles/other")));
        }));
    }

    @Test
    void unknownGroupFails() {
        call("getGroupEffectiveRoles", Map.of("realm", realm, "path", "/nope"), error("404"));
    }

    @Test
    void unknownUserFails() {
        call("getUserEffectiveRoles", Map.of("realm", realm, "userId", UUID.randomUUID().toString()), error("404"));
    }
}
