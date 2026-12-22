package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.UserHelpdeskToolsTest.call;
import static io.github.strengthened.keycloakmcp.tools.UserHelpdeskToolsTest.error;
import static io.github.strengthened.keycloakmcp.tools.UserHelpdeskToolsTest.ok;
import static io.github.strengthened.keycloakmcp.tools.UserHelpdeskToolsTest.okText;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.GroupRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;
import org.keycloak.representations.idm.RolesRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import io.quarkus.test.junit.QuarkusTest;

/**
 * The group, realm role and client role write tools in flag mode, each test in its own throwaway realm: groups /a
 * (attribute x, subgroup /a/a1) and /b (member alice), realm roles r1, r2 and r3, a bearer-only client api with roles
 * read and write, and users alice and bob.
 */
@QuarkusTest
class GroupsRolesToolsTest {

    static final String PREFIX = "tmp-gr-";

    @Inject
    Keycloak keycloak;

    String realm;
    String alice;
    String bob;

    @BeforeEach
    void createRealm() {
        RealmRepresentation created = new RealmRepresentation();
        created.setRealm(PREFIX + UUID.randomUUID());
        created.setEnabled(true);
        RolesRepresentation roles = new RolesRepresentation();
        roles.setRealm(List.of(ClientMapperToolsTest.role("r1"), ClientMapperToolsTest.role("r2"),
                ClientMapperToolsTest.role("r3")));
        roles.setClient(Map.of("api", List.of(ClientMapperToolsTest.role("read"), ClientMapperToolsTest.role("write"))));
        created.setRoles(roles);
        created.setClients(List.of(ClientMapperToolsTest.client("api", "openid-connect", false, true)));
        GroupRepresentation a = group("a");
        a.setAttributes(Map.of("x", List.of("1")));
        a.setSubGroups(List.of(group("a1")));
        created.setGroups(List.of(a, group("b")));
        UserRepresentation aliceUser = UserHelpdeskToolsTest.user("alice", "alice@example.org", "alice");
        aliceUser.setGroups(List.of("/b"));
        created.setUsers(List.of(aliceUser, UserHelpdeskToolsTest.user("bob", "bob@example.org", "bob")));
        keycloak.realms().create(created);
        realm = created.getRealm();
        alice = kc().users().search("alice", true).getFirst().getId();
        bob = kc().users().search("bob", true).getFirst().getId();
    }

    @AfterEach
    void deleteRealms() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith(PREFIX))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
    }

    static GroupRepresentation group(String name) {
        GroupRepresentation group = new GroupRepresentation();
        group.setName(name);
        return group;
    }

    RealmResource kc() {
        return keycloak.realm(realm);
    }

    Map<String, Object> args(Object... pairs) {
        Map<String, Object> args = new HashMap<>(Map.of("realm", realm));
        for (int i = 0; i < pairs.length; i += 2) {
            args.put((String) pairs[i], pairs[i + 1]);
        }
        return args;
    }

    GroupRepresentation byPath(String path) {
        return kc().getGroupByPath(path);
    }

    List<String> groupPaths() {
        return kc().groups().groups(null, 0, 100, true).stream()
                .flatMap(g -> Stream.concat(Stream.of(g.getPath()),
                        kc().groups().group(g.getId()).getSubGroups(0, 100, true).stream().map(GroupRepresentation::getPath)))
                .sorted().toList();
    }

    boolean isMember(String userId, String path) {
        return kc().users().get(userId).groups().stream().anyMatch(g -> g.getPath().equals(path));
    }

    RoleRepresentation adminRole(String name) {
        String rm = kc().clients().findByClientId("realm-management").getFirst().getId();
        return kc().clients().get(rm).roles().get(name).toRepresentation();
    }

    void mapAdminRole(String path, String name) {
        String rm = kc().clients().findByClientId("realm-management").getFirst().getId();
        kc().groups().group(byPath(path).getId()).roles().clientLevel(rm).add(List.of(adminRole(name)));
    }

    // Groups

    @Test
    void renameKeepsAttributesAndMovesSubgroupPaths() {
        call("updateGroup", args("path", "/a", "name", "a2"), ok(group -> {
            assertEquals("/a2", group.get("path").asText());
            assertEquals("1", group.at("/attributes/x/0").asText());
        }));
        assertEquals(List.of("/a2", "/a2/a1", "/b"), groupPaths());
    }

    @Test
    void suppliedAttributesReplaceTheirKeysOnly() {
        call("updateGroup", args("path", "/a", "attributes", Map.of("y", List.of("2"))), ok(group -> {
            assertEquals("1", group.at("/attributes/x/0").asText());
            assertEquals("2", group.at("/attributes/y/0").asText());
        }));
        call("updateGroup", args("path", "/a", "attributes", Map.of("x", List.of("9"))),
                ok(group -> assertEquals("9", group.at("/attributes/x/0").asText())));
        assertEquals(Map.of("x", List.of("9"), "y", List.of("2")), byPath("/a").getAttributes());
    }

    @Test
    void renameToASiblingNameFails() {
        call("updateGroup", args("path", "/a", "name", "b"), error("409"));
        assertEquals(List.of("/a", "/a/a1", "/b"), groupPaths());
    }

    @Test
    void moveKeepsTheMembers() {
        call("moveGroup", args("path", "/b", "parentPath", "/a"),
                ok(group -> assertEquals("/a/b", group.get("path").asText())));
        assertTrue(isMember(alice, "/a/b"));
    }

    @Test
    void moveToTheTopLevel() {
        call("moveGroup", args("path", "/a/a1"), ok(group -> assertEquals("/a1", group.get("path").asText())));
        assertEquals(List.of("/a", "/a1", "/b"), groupPaths());
    }

    @Test
    void moveUnderItselfOrItsOwnSubgroupFails() {
        call("moveGroup", args("path", "/a", "parentPath", "/a/a1"),
                error("Group /a cannot move under itself or its own subgroup /a/a1. Nothing was changed."));
        call("moveGroup", args("path", "/a", "parentPath", "/a"), error("cannot move under itself"));
        assertEquals(List.of("/a", "/a/a1", "/b"), groupPaths());
    }

    @Test
    void moveUnderAGroupWithAdminRolesNeedsConfirm() {
        mapAdminRole("/a", "manage-users");

        call("moveGroup", args("path", "/b", "parentPath", "/a"), error("manage-users", "confirm=true"));
        assertTrue(isMember(alice, "/b"));

        call("moveGroup", args("path", "/b", "parentPath", "/a", "confirm", true),
                ok(group -> assertEquals("/a/b", group.get("path").asText())));
    }

    // Group roles

    List<String> groupRealmRoles(String path) {
        return kc().groups().group(byPath(path).getId()).roles().realmLevel().listAll().stream()
                .map(RoleRepresentation::getName).sorted().toList();
    }

    @Test
    void mapsRealmAndClientRolesToAGroup() {
        call("assignGroupRole", args("path", "/a", "role", "r1"),
                ok(group -> assertEquals("r1", group.at("/realmRoles/0").asText())));
        call("assignGroupRole", args("path", "/a", "role", "read", "roleClientId", "api"),
                ok(group -> assertEquals("read", group.at("/clientRoles/api/0").asText())));
        call("assignGroupRole", args("path", "/a", "role", "r1"), ok(group -> {
        }));
        assertEquals(List.of("r1"), groupRealmRoles("/a"));
    }

    @Test
    void mappingAnUnknownRoleFails() {
        call("assignGroupRole", args("path", "/a", "role", "nope"), error("Role nope not found in realm " + realm));
        call("assignGroupRole", args("path", "/a", "role", "nope", "roleClientId", "api"),
                error("Role nope of client api not found in realm " + realm));
        assertEquals(List.of(), groupRealmRoles("/a"));
    }

    @Test
    void mappingAnAdminRoleNeedsConfirm() {
        call("assignGroupRole", args("path", "/a", "role", "manage-users", "roleClientId", "realm-management"),
                error("manage-users", "confirm=true"));
        kc().roles().get("r3").addComposites(List.of(adminRole("view-users")));
        call("assignGroupRole", args("path", "/a", "role", "r3"), error("view-users", "confirm=true"));
        assertEquals(List.of(), groupRealmRoles("/a"));

        call("assignGroupRole", args("path", "/a", "role", "r3", "confirm", true),
                ok(group -> assertEquals("r3", group.at("/realmRoles/0").asText())));
    }

    @Test
    void unmapsARoleAndRefusesAnUnmappedOne() {
        call("assignGroupRole", args("path", "/a", "role", "r1"), ok(group -> {
        }));
        call("unassignGroupRole", args("path", "/a", "role", "r1"),
                ok(group -> assertEquals(0, group.get("realmRoles").size())));
        call("unassignGroupRole", args("path", "/a", "role", "r2"),
                error("Role r2 is not mapped to group /a in realm " + realm + ". Nothing was changed."));
        call("unassignGroupRole", args("path", "/a", "role", "read", "roleClientId", "api"),
                error("Role read of client api is not mapped to group /a"));
    }

    // Realm roles

    RoleRepresentation realmRole(String name) {
        return kc().roles().get(name).toRepresentation();
    }

    List<String> composites(String role) {
        return kc().roles().get(role).getRoleComposites().stream().map(RoleRepresentation::getName).sorted().toList();
    }

    @Test
    void roleAttributesAreSetReplacedAndRemovedKeyByKey() {
        RoleRepresentation r1 = realmRole("r1");
        r1.setDescription("one");
        r1.setAttributes(Map.of("keep", List.of("k"), "cost", List.of("1"), "drop", List.of("d")));
        kc().roles().get("r1").update(r1);

        call("updateRealmRole",
                args("name", "r1", "attributes", Map.of("cost", List.of("2", "3"), "new", List.of("n"), "drop", List.of())),
                ok(role -> {
                    assertEquals("r1", role.get("name").asText());
                    assertEquals("one", role.get("description").asText());
                    assertEquals("3", role.at("/attributes/cost/1").asText(), role.toString());
                }));

        assertEquals(Map.of("keep", List.of("k"), "cost", List.of("2", "3"), "new", List.of("n")),
                realmRole("r1").getAttributes());
        assertEquals("one", realmRole("r1").getDescription());
        call("getRole", args("name", "r1"), ok(role -> {
            assertEquals("k", role.at("/attributes/keep/0").asText(), role.toString());
            assertEquals(3, role.get("attributes").size(), role.toString());
        }));
    }

    @Test
    void clientRolesTakeAttributes() {
        call("updateClientRole", args("clientId", "api", "name", "read", "attributes", Map.of("tier", List.of("gold"))),
                ok(role -> assertEquals("gold", role.at("/attributes/tier/0").asText(), role.toString())));
        call("getRole", args("clientId", "api", "name", "read"),
                ok(role -> assertEquals("gold", role.at("/attributes/tier/0").asText(), role.toString())));
    }

    @Test
    void refusesAttributesKeycloakCannotStore() {
        String longest = "x".repeat(255);
        String tooLong = "x".repeat(256);

        assertAll(
                () -> call("updateRealmRole", args("name", "r1", "attributes", Map.of("k", List.of(tooLong))),
                        error("at most 255 characters", "Nothing was changed.")),
                () -> call("updateRealmRole", args("name", "r1", "attributes", Map.of(tooLong, List.of("v"))),
                        error("at most 255 characters", "Nothing was changed.")),
                () -> call("updateRealmRole", args("name", "r1", "attributes", Map.of(" ", List.of("v"))),
                        error("cannot be blank", "Nothing was changed.")),
                () -> call("updateRealmRole",
                        args("name", "r1", "attributes", Map.of("k", Collections.singletonList(null))),
                        error("cannot be null", "Nothing was changed.")),
                () -> call("updateClientRole",
                        args("clientId", "api", "name", "read", "attributes", Map.of("k", List.of(tooLong))),
                        error("at most 255 characters")));
        assertEquals(null, realmRole("r1").getDescription());
        call("getRole", args("name", "r1"), ok(role -> assertEquals(0, role.get("attributes").size(), role.toString())));
        call("updateRealmRole", args("name", "r1", "attributes", Map.of(longest, List.of(longest))),
                ok(role -> assertEquals(longest, role.get("attributes").get(longest).get(0).asText())));
    }

    @Test
    void renameKeepsTheHoldersAndTheDescription() {
        RoleRepresentation r1 = realmRole("r1");
        r1.setDescription("one");
        kc().roles().get("r1").update(r1);
        kc().users().get(alice).roles().realmLevel().add(List.of(realmRole("r1")));

        call("updateRealmRole", args("name", "r1", "newName", "r1x"), ok(role -> {
            assertEquals("r1x", role.get("name").asText());
            assertEquals("one", role.get("description").asText());
        }));
        assertTrue(kc().users().get(alice).roles().realmLevel().listAll().stream()
                .anyMatch(r -> r.getName().equals("r1x")));
    }

    @Test
    void descriptionChangeKeepsTheName() {
        call("updateRealmRole", args("name", "r2", "description", "two"), ok(role -> {
            assertEquals("r2", role.get("name").asText());
            assertEquals("two", role.get("description").asText());
        }));
    }

    @Test
    void builtInRolesKeepTheirNames() {
        call("updateRealmRole", args("name", "offline_access", "newName", "offline"),
                error("Role offline_access is built into Keycloak and cannot be renamed. Nothing was changed."));
        call("updateRealmRole", args("name", "default-roles-" + realm, "newName", "defaults"),
                error("is built into Keycloak and cannot be renamed"));
        call("updateRealmRole", args("name", "offline_access", "description", "changed"),
                ok(role -> assertEquals("changed", role.get("description").asText())));
        assertEquals("offline_access", realmRole("offline_access").getName());
    }

    @Test
    void renameToAnExistingRoleFails() {
        call("updateRealmRole", args("name", "r1", "newName", "r2"), error("409"));
        assertEquals("r1", realmRole("r1").getName());
    }

    @Test
    void addsAndRemovesComposites() {
        call("addCompositeRole", args("role", "r2", "composite", "r3"), okText("r2", "r3"));
        call("addCompositeRole", args("role", "r2", "composite", "read", "compositeClientId", "api"), okText("read"));
        assertEquals(List.of("r3", "read"), composites("r2"));

        call("removeCompositeRole", args("role", "r2", "composite", "r3"), okText("r3"));
        call("removeCompositeRole", args("role", "r2", "composite", "r3"),
                error("Role r2 does not contain r3. Nothing was changed."));
        call("removeCompositeRole", args("role", "r2", "composite", "write", "compositeClientId", "api"),
                error("Role r2 does not contain write of client api"));
        assertEquals(List.of("read"), composites("r2"));
    }

    @Test
    void compositesRefuseSelfAndCycles() {
        kc().roles().get("r2").addComposites(List.of(realmRole("r3")));

        call("addCompositeRole", args("role", "r3", "composite", "r2"),
                error("Adding r2 to r3 would make r3 contain itself. Nothing was changed."));
        call("addCompositeRole", args("role", "r2", "composite", "r2"), error("would make r2 contain itself"));
        assertEquals(List.of(), composites("r3"));
        assertEquals(List.of("r3"), composites("r2"));
    }

    @Test
    void addingAnAdminCompositeNeedsConfirm() {
        call("addCompositeRole", args("role", "r2", "composite", "manage-users", "compositeClientId",
                "realm-management"), error("manage-users", "confirm=true"));
        assertEquals(List.of(), composites("r2"));

        call("addCompositeRole", args("role", "r2", "composite", "manage-users", "compositeClientId",
                "realm-management", "confirm", true), okText("manage-users"));
        assertEquals(List.of("manage-users"), composites("r2"));
    }

    // Client roles

    List<String> apiRoles() {
        String api = kc().clients().findByClientId("api").getFirst().getId();
        return kc().clients().get(api).roles().list().stream().map(RoleRepresentation::getName).sorted().toList();
    }

    List<String> userApiRoles(String userId) {
        String api = kc().clients().findByClientId("api").getFirst().getId();
        return kc().users().get(userId).roles().clientLevel(api).listAll().stream().map(RoleRepresentation::getName)
                .sorted().toList();
    }

    @Test
    void createsUpdatesAndDeletesAClientRole() {
        call("createClientRole", args("clientId", "api", "name", "admin", "description", "all"), ok(role -> {
            assertEquals("admin", role.get("name").asText());
            assertTrue(role.get("clientRole").asBoolean());
        }));
        call("createClientRole", args("clientId", "api", "name", "admin"), error("409"));
        call("updateClientRole", args("clientId", "api", "name", "admin", "newName", "superuser"), ok(role -> {
            assertEquals("superuser", role.get("name").asText());
            assertEquals("all", role.get("description").asText());
        }));
        call("updateClientRole", args("clientId", "api", "name", "superuser", "description", "everything"),
                ok(role -> assertEquals("everything", role.get("description").asText())));
        call("deleteClientRole", args("clientId", "api", "name", "superuser"), error("confirm=true"));
        assertEquals(List.of("read", "superuser", "write"), apiRoles());

        call("deleteClientRole", args("clientId", "api", "name", "superuser", "confirm", true), okText("superuser"));
        assertEquals(List.of("read", "write"), apiRoles());
    }

    @Test
    void rolesOfBuiltInClientsCannotChange() {
        assertAll(
                () -> call("createClientRole", args("clientId", "realm-management", "name", "custom"),
                        error("Client realm-management is built into Keycloak; its roles cannot change. Nothing was changed.")),
                () -> call("updateClientRole", args("clientId", "account", "name", "manage-account", "description", "x"),
                        error("Client account is built into Keycloak")),
                () -> call("deleteClientRole", args("clientId", "broker", "name", "read-token", "confirm", true),
                        error("Client broker is built into Keycloak")));
    }

    @Test
    void assignsAndUnassignsAClientRole() {
        call("assignClientRole", args("userId", bob, "expectedUsername", "bob", "clientId", "api", "role", "read"),
                okText("read", "api"));
        assertEquals(List.of("read"), userApiRoles(bob));

        call("unassignClientRole", args("userId", bob, "expectedUsername", "bob", "clientId", "api", "role", "read"),
                okText("read"));
        call("unassignClientRole", args("userId", bob, "expectedUsername", "bob", "clientId", "api", "role", "read"),
                error("User bob does not hold role read of client api directly. Nothing was changed."));
        assertEquals(List.of(), userApiRoles(bob));
    }

    @Test
    void assigningAnAdminClientRoleNeedsConfirm() {
        Map<String, Object> grant = args("userId", bob, "expectedUsername", "bob", "clientId", "realm-management",
                "role", "manage-users");
        assertAll(() -> call("assignClientRole", grant, error("manage-users", "confirm=true")));
        grant.put("confirm", true);
        assertAll(() -> call("assignClientRole", grant, okText("manage-users")));
    }

    @Test
    void clientRoleGrantsCheckTheUsername() {
        call("assignClientRole", args("userId", bob, "expectedUsername", "alice", "clientId", "api", "role", "read"),
                error("is bob, not alice. Nothing was changed."));
        assertEquals(List.of(), userApiRoles(bob));
    }

    @Test
    void groupWritesRefuseTheMasterRealm() {
        assertAll(
                () -> call("updateGroup", Map.of("realm", "master", "path", "/a", "name", "x"), error("master")),
                () -> call("moveGroup", Map.of("realm", "master", "path", "/a"), error("master")),
                () -> call("assignGroupRole", Map.of("realm", "master", "path", "/a", "role", "r1"), error("master")),
                () -> call("unassignGroupRole", Map.of("realm", "master", "path", "/a", "role", "r1"), error("master")),
                () -> call("updateRealmRole", Map.of("realm", "master", "name", "r1", "description", "x"), error("master")),
                () -> call("addCompositeRole", Map.of("realm", "master", "role", "r1", "composite", "r2"), error("master")),
                () -> call("removeCompositeRole", Map.of("realm", "master", "role", "r1", "composite", "r2"), error("master")),
                () -> call("createClientRole", Map.of("realm", "master", "clientId", "api", "name", "x"), error("master")),
                () -> call("updateClientRole", Map.of("realm", "master", "clientId", "api", "name", "x", "description", "y"),
                        error("master")),
                () -> call("deleteClientRole", Map.of("realm", "master", "clientId", "api", "name", "x", "confirm", true),
                        error("master")),
                () -> call("assignClientRole",
                        Map.of("realm", "master", "userId", bob, "expectedUsername", "bob", "clientId", "api", "role", "read"),
                        error("master")),
                () -> call("unassignClientRole",
                        Map.of("realm", "master", "userId", bob, "expectedUsername", "bob", "clientId", "api", "role", "read"),
                        error("master")));
    }
}
