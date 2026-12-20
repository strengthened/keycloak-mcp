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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.OrganizationGroupsResource;
import org.keycloak.admin.client.resource.OrganizationResource;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.GroupRepresentation;
import org.keycloak.representations.idm.OrganizationRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import com.fasterxml.jackson.databind.JsonNode;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/**
 * The organization group tools in flag mode, each test in its own throwaway realm with organizations on, holding
 * the organization Acme with the groups /eng (description and attribute), /eng/backend, /eng/backend/api and /ops.
 */
@QuarkusTest
class OrganizationGroupToolsTest {

    @Inject
    Keycloak keycloak;

    String realm;
    String acme;
    String eng;
    String backend;
    String api;
    String ops;
    String alice;
    String bob;

    @BeforeEach
    void createRealm() {
        RealmRepresentation created = new RealmRepresentation();
        created.setRealm("tmp-orggrp-" + UUID.randomUUID());
        created.setEnabled(true);
        created.setOrganizationsEnabled(true);
        keycloak.realms().create(created);
        realm = created.getRealm();

        OrganizationRepresentation org = new OrganizationRepresentation();
        org.setName("Acme");
        org.setEnabled(true);
        acme = CreatedResponseUtil.getCreatedId(kc().organizations().create(org));
        eng = topGroup("eng", "Engineering", Map.of("cost", List.of("42")));
        backend = subGroup(eng, "backend");
        api = subGroup(backend, "api");
        ops = topGroup("ops", null, Map.of());
        alice = createUser("alice");
        bob = createUser("bob");
        org().members().addMember(alice).close();
        org().members().addMember(bob).close();
        groups().group(eng).addMember(alice);
        groups().group(eng).addMember(bob);
    }

    @AfterEach
    void deleteRealms() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith("tmp-orggrp-"))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
    }

    RealmResource kc() {
        return keycloak.realm(realm);
    }

    OrganizationResource org() {
        return kc().organizations().get(acme);
    }

    OrganizationGroupsResource groups() {
        return org().groups();
    }

    String topGroup(String name, String description, Map<String, List<String>> attributes) {
        GroupRepresentation group = new GroupRepresentation();
        group.setName(name);
        group.setDescription(description);
        group.setAttributes(new HashMap<>(attributes));
        return CreatedResponseUtil.getCreatedId(groups().addTopLevelGroup(group));
    }

    String subGroup(String parent, String name) {
        GroupRepresentation group = new GroupRepresentation();
        group.setName(name);
        return CreatedResponseUtil.getCreatedId(groups().group(parent).addSubGroup(group));
    }

    String createUser(String username) {
        UserRepresentation user = new UserRepresentation();
        user.setUsername(username);
        user.setEmail(username + "@example.org");
        user.setEnabled(true);
        return CreatedResponseUtil.getCreatedId(kc().users().create(user));
    }

    Map<String, Object> args(Object... keysAndValues) {
        Map<String, Object> args = new HashMap<>(Map.of("realm", realm, "organization", "Acme"));
        for (int i = 0; i < keysAndValues.length; i += 2) {
            args.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return args;
    }

    @Test
    void listOrganizationGroupsWalksTheWholeTree() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listOrganizationGroups", args(), response -> {
                    assertFalse(response.isError(), text(response));
                    List<String> paths = new ArrayList<>();
                    Map<String, Long> counts = new HashMap<>();
                    for (JsonNode group : readTree(text(response))) {
                        paths.add(group.get("path").asText());
                        counts.put(group.get("path").asText(), group.get("subGroupCount").asLong());
                    }
                    assertEquals(List.of("/eng", "/eng/backend", "/eng/backend/api", "/ops"), paths);
                    assertEquals(Map.of("/eng", 1L, "/eng/backend", 1L, "/eng/backend/api", 0L, "/ops", 0L), counts);
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void getOrganizationGroupByPath() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getOrganizationGroup", args("path", "/eng"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode group = readTree(text(response));
                    assertEquals(eng, group.get("id").asText());
                    assertEquals("eng", group.get("name").asText());
                    assertEquals("/eng", group.get("path").asText());
                    assertEquals("Engineering", group.get("description").asText());
                    assertEquals(1, group.get("subGroupCount").asLong());
                    assertEquals("42", group.get("attributes").get("cost").get(0).asText());
                    assertFalse(group.has("realmRoles"), text(response));
                })
                .toolsCall("getOrganizationGroup", args("path", "/eng/backend/api"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode group = readTree(text(response));
                    assertEquals(api, group.get("id").asText());
                    assertEquals(0, group.get("subGroupCount").asLong());
                })
                .toolsCall("getOrganizationGroup", args("path", "/eng/nope"), response -> {
                    assertTrue(response.isError());
                    assertEquals("Group /eng/nope not found in organization Acme (" + acme + ")", text(response));
                })
                .toolsCall("getOrganizationGroup", args("organization", "Nope", "path", "/eng"), response -> {
                    assertTrue(response.isError());
                    assertEquals("Organization Nope not found in realm " + realm, text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void getOrganizationGroupMembersShowsTheMembershipType() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getOrganizationGroupMembers", args("path", "/eng"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode members = readTree(text(response));
                    assertEquals(2, members.size(), text(response));
                    for (JsonNode member : members) {
                        assertEquals("UNMANAGED", member.get("membershipType").asText(), text(response));
                        assertTrue(member.get("email").asText().endsWith("@example.org"), text(response));
                    }
                })
                .toolsCall("getOrganizationGroupMembers", args("path", "/eng", "first", 1, "max", 1), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals(1, readTree(text(response)).size(), text(response));
                })
                .toolsCall("getOrganizationGroupMembers", args("path", "/eng/backend"), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals(0, readTree(text(response)).size(), text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void createOrganizationGroupAtTheTopAndUnderAParent() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("createOrganizationGroup", args("name", "qa"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode group = readTree(text(response));
                    assertEquals("/qa", group.get("path").asText());
                    assertEquals(0, group.get("subGroupCount").asLong());
                })
                .toolsCall("createOrganizationGroup", args("name", "web", "parentPath", "/eng"), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals("/eng/web", readTree(text(response)).get("path").asText());
                })
                .toolsCall("createOrganizationGroup", args("name", "eng"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("Group with the given name already exists."), text(response));
                })
                .toolsCall("createOrganizationGroup", args("name", "backend", "parentPath", "/eng"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("Sibling group with the given name already exists"),
                            text(response));
                })
                .toolsCall("createOrganizationGroup", args("name", "x", "parentPath", "/nope"), response -> {
                    assertTrue(response.isError());
                    assertEquals("Group /nope not found in organization Acme (" + acme + ")", text(response));
                })
                .thenAssertResults();
        assertEquals(List.of("backend", "web"), groups().group(eng).getSubGroups(null, null, 0, 10).stream()
                .map(GroupRepresentation::getName).sorted().toList());
        assertEquals(3, groups().getAll(null, null, null, 0, 10, true, false).size());

        client.disconnect();
    }

    @Test
    void updateOrganizationGroupKeepsDescriptionAndOtherAttributes() {
        subGroup(eng, "frontend");
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("updateOrganizationGroup", args("path", "/eng", "name", "engineering"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode group = readTree(text(response));
                    assertEquals("/engineering", group.get("path").asText());
                    assertEquals("Engineering", group.get("description").asText());
                    assertEquals("42", group.get("attributes").get("cost").get(0).asText());
                })
                .thenAssertResults();
        client.when()
                .toolsCall("updateOrganizationGroup", args("path", "/engineering", "attributes",
                        Map.of("tier", List.of("gold"))), response -> {
                            assertFalse(response.isError(), text(response));
                            JsonNode attributes = readTree(text(response)).get("attributes");
                            assertEquals("42", attributes.get("cost").get(0).asText(), text(response));
                            assertEquals("gold", attributes.get("tier").get(0).asText(), text(response));
                        })
                .toolsCall("getOrganizationGroup", args("path", "/engineering/backend"), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals(backend, readTree(text(response)).get("id").asText());
                })
                .toolsCall("updateOrganizationGroup", args("path", "/engineering/backend", "name", "frontend"),
                        response -> {
                            assertTrue(response.isError());
                            assertEquals("A sibling of /engineering/backend is already named frontend. Nothing was"
                                    + " changed.", text(response));
                        })
                .toolsCall("updateOrganizationGroup", args("path", "/nope", "name", "x"), response -> {
                    assertTrue(response.isError());
                    assertEquals("Group /nope not found in organization Acme (" + acme + ")", text(response));
                })
                .thenAssertResults();
        assertEquals("Engineering", groups().group(eng).toRepresentation(false).getDescription());
        assertEquals("backend", groups().group(backend).toRepresentation(false).getName());

        client.disconnect();
    }

    @Test
    void groupWritesRefuseMaster() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("createOrganizationGroup", Map.of("realm", "master", "organization", "Acme", "name", "x"),
                        response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith("createOrganizationGroup is refused for the master"
                                    + " realm"), text(response));
                        })
                .toolsCall("updateOrganizationGroup", Map.of("realm", "master", "organization", "Acme", "path",
                        "/x"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith("updateOrganizationGroup is refused for the master"
                                    + " realm"), text(response));
                        })
                .toolsCall("moveOrganizationGroup", Map.of("realm", "master", "organization", "Acme", "path", "/x",
                        "confirm", true), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith("moveOrganizationGroup is refused for the master"
                                    + " realm"), text(response));
                        })
                .toolsCall("deleteOrganizationGroup", Map.of("realm", "master", "organization", "Acme", "path",
                        "/x", "confirm", true), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith("deleteOrganizationGroup is refused for the master"
                                    + " realm"), text(response));
                        })
                .toolsCall("addOrganizationGroupMember", Map.of("realm", "master", "organization", "Acme", "path",
                        "/x", "userId", "x", "expectedUsername", "x"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith("addOrganizationGroupMember is refused for the master"
                                    + " realm"), text(response));
                        })
                .toolsCall("removeOrganizationGroupMember", Map.of("realm", "master", "organization", "Acme", "path",
                        "/x", "userId", "x", "expectedUsername", "x"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith("removeOrganizationGroupMember is refused for the"
                                    + " master realm"), text(response));
                        })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void moveOrganizationGroupNeedsConfirmationAndTakesTheSubtree() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("moveOrganizationGroup", args("path", "/eng/backend", "parentPath", "/ops"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("confirm=true"), text(response));
                })
                .thenAssertResults();
        assertEquals("/eng/backend", groups().group(backend).toRepresentation(false).getPath());
        client.when()
                .toolsCall("moveOrganizationGroup", args("path", "/eng/backend", "parentPath", "/ops", "confirm",
                        true), response -> {
                            assertFalse(response.isError(), text(response));
                            JsonNode group = readTree(text(response));
                            assertEquals(backend, group.get("id").asText());
                            assertEquals("/ops/backend", group.get("path").asText());
                        })
                .thenAssertResults();
        assertEquals("/ops/backend/api", groups().group(api).toRepresentation(false).getPath());
        client.when()
                .toolsCall("moveOrganizationGroup", args("path", "/ops/backend", "confirm", true), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals("/backend", readTree(text(response)).get("path").asText());
                })
                .thenAssertResults();
        client.when()
                .toolsCall("moveOrganizationGroup", args("path", "/eng", "parentPath", "/eng", "confirm", true),
                        response -> {
                            assertTrue(response.isError());
                            assertEquals("Group /eng cannot move under itself or its own subgroup /eng. Nothing was"
                                    + " changed.", text(response));
                        })
                .toolsCall("moveOrganizationGroup", args("path", "/backend", "parentPath", "/backend/api", "confirm",
                        true), response -> {
                            assertTrue(response.isError());
                            assertEquals("Group /backend cannot move under itself or its own subgroup /backend/api."
                                    + " Nothing was changed.", text(response));
                        })
                .toolsCall("moveOrganizationGroup", args("path", "/eng", "parentPath", "/nope", "confirm", true),
                        response -> {
                            assertTrue(response.isError());
                            assertEquals("Group /nope not found in organization Acme (" + acme + ")", text(response));
                        })
                .thenAssertResults();
        assertEquals("/backend", groups().group(backend).toRepresentation(false).getPath());

        client.disconnect();
    }

    @Test
    void deleteOrganizationGroupNeedsConfirmationAndKeepsTheMembers() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("deleteOrganizationGroup", args("path", "/eng"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("confirm=true"), text(response));
                })
                .thenAssertResults();
        assertEquals("eng", groups().group(eng).toRepresentation(false).getName());
        client.when()
                .toolsCall("deleteOrganizationGroup", args("path", "/eng", "confirm", true), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals("Deleted group /eng of organization Acme (" + acme + ") in realm " + realm
                            + " with its subgroups; its members stay users", text(response));
                })
                .thenAssertResults();
        client.when()
                .toolsCall("listOrganizationGroups", args(), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode list = readTree(text(response));
                    assertEquals(1, list.size(), text(response));
                    assertEquals("/ops", list.get(0).get("path").asText());
                })
                .toolsCall("deleteOrganizationGroup", args("path", "/eng", "confirm", true), response -> {
                    assertTrue(response.isError());
                    assertEquals("Group /eng not found in organization Acme (" + acme + ")", text(response));
                })
                .thenAssertResults();
        assertEquals("alice", kc().users().get(alice).toRepresentation().getUsername());
        assertEquals(2, org().members().count());

        client.disconnect();
    }

    @Test
    void addOrganizationGroupMember() {
        String carol = createUser("carol");
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("addOrganizationGroupMember", args("path", "/ops", "userId", alice, "expectedUsername",
                        "alice"), response -> {
                            assertFalse(response.isError(), text(response));
                            assertEquals("Added user alice (" + alice + ") to group /ops of organization Acme (" + acme
                                    + ") in realm " + realm, text(response));
                        })
                .toolsCall("addOrganizationGroupMember", args("path", "/ops", "userId", carol, "expectedUsername",
                        "carol"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("User is not member of the organization"),
                                    text(response));
                        })
                .toolsCall("addOrganizationGroupMember", args("path", "/ops", "userId", bob, "expectedUsername",
                        "alice"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("bob"), text(response));
                        })
                .thenAssertResults();
        client.when()
                .toolsCall("addOrganizationGroupMember", args("path", "/ops", "userId", alice, "expectedUsername",
                        "alice"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("User is already a member of the group"),
                                    text(response));
                        })
                .toolsCall("getOrganizationGroupMembers", args("path", "/ops"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode members = readTree(text(response));
                    assertEquals(1, members.size(), text(response));
                    assertEquals("alice", members.get(0).get("username").asText());
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void removeOrganizationGroupMemberKeepsTheOrganizationMembership() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("removeOrganizationGroupMember", args("path", "/eng", "userId", alice, "expectedUsername",
                        "alice"), response -> {
                            assertFalse(response.isError(), text(response));
                            assertEquals("Removed user alice (" + alice + ") from group /eng of organization Acme ("
                                    + acme + ") in realm " + realm + "; alice stays an organization member",
                                    text(response));
                        })
                .thenAssertResults();
        client.when()
                .toolsCall("removeOrganizationGroupMember", args("path", "/eng", "userId", alice, "expectedUsername",
                        "alice"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("User not a member"), text(response));
                        })
                .toolsCall("removeOrganizationGroupMember", args("path", "/eng", "userId", bob, "expectedUsername",
                        "alice"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("bob"), text(response));
                        })
                .thenAssertResults();
        assertEquals(List.of(bob), groups().group(eng).getMembers(0, 10, true).stream().map(m -> m.getId()).toList());
        assertEquals(2, org().members().count());

        client.disconnect();
    }
}
