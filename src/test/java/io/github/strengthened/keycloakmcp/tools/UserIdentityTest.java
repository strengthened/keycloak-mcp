package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.items;
import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.AdminEventRepresentation;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.GroupRepresentation;
import org.keycloak.representations.idm.RealmEventsConfigRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/** Over HTTP the tools reach Keycloak as the signed-in user, through a token exchanged by keycloak-mcp-server. */
@QuarkusTest
class UserIdentityTest {

    static final String EXCHANGE_CLIENT = "keycloak-mcp-server";
    static final String FORBIDDEN = "Keycloak returned 403 Forbidden";

    @Inject
    Keycloak keycloak;

    RealmEventsConfigRepresentation saved;
    String username;

    RealmResource acme() {
        return keycloak.realm("acme");
    }

    RealmResource master() {
        return keycloak.realm("master");
    }

    @BeforeEach
    void recordAdminEvents() {
        saved = acme().getRealmEventsConfig();
        RealmEventsConfigRepresentation on = acme().getRealmEventsConfig();
        on.setAdminEventsEnabled(true);
        on.setEnabledEventTypes(null);
        acme().updateRealmEventsConfig(on);
        username = "tmp-uid-" + UUID.randomUUID();
    }

    @AfterEach
    void restore() {
        acme().users().searchByUsername(username, true).forEach(u -> acme().users().delete(u.getId()).close());
        master().users().searchByUsername(username, true).forEach(u -> master().users().delete(u.getId()).close());
        acme().groups().groups(username, 0, 10).forEach(g -> acme().groups().group(g.getId()).remove());
        acme().roles().list(username, true).forEach(r -> acme().roles().deleteRole(r.getName()));
        EventToolsTest.restore(acme(), saved);
    }

    @Test
    void adminEventNamesTheSignedInUserAndTheExchangeClient() {
        McpClients.connected().when()
                .toolsCall("createUser", Map.of("realm", "acme", "username", username), response -> {
                    assertFalse(response.isError(), text(response));
                })
                .thenAssertResults();

        String userId = acme().users().searchByUsername(username, true).getFirst().getId();
        List<AdminEventRepresentation> events = acme().getAdminEvents(List.of("CREATE"), null, null, null, null,
                "users/" + userId, null, null, 0, 10);
        assertEquals(1, events.size(), events.toString());
        assertEquals(master().users().searchByUsername(McpClients.ADMIN_USER, true).getFirst().getId(),
                events.getFirst().getAuthDetails().getUserId());
        assertEquals(master().clients().findByClientId(EXCHANGE_CLIENT).getFirst().getId(),
                events.getFirst().getAuthDetails().getClientId());
    }

    @Test
    void viewerReadsUsersOfAcme() {
        McpClients.connected(McpClients.VIEWER_USER).when()
                .toolsCall("searchUsers", Map.of("realm", "acme", "search", "jdoe"), response -> {
                    assertFalse(response.isError(), text(response));
                    assertTrue(text(response).contains("\"username\":\"jdoe\""), text(response));
                })
                .thenAssertResults();
    }

    @Test
    void viewerCannotCreateAUser() {
        McpClients.connected(McpClients.VIEWER_USER).when()
                .toolsCall("createUser", Map.of("realm", "acme", "username", username), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).startsWith(FORBIDDEN), text(response));
                })
                .thenAssertResults();

        assertTrue(acme().users().searchByUsername(username, true).isEmpty());
    }

    @Test
    void viewerSeesOnlyAcme() {
        McpClients.connected(McpClients.VIEWER_USER).when()
                .toolsCall("listRealms", Map.of(), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals(List.of("acme"), items(response).stream().map(r -> r.get("name").asText()).toList());
                })
                .thenAssertResults();
    }

    static final String UNCHECKED = "could not check whether it carries admin roles of realm-management";

    /** A realm role named after this test's user that holds manage-users of acme's realm-management client. */
    String createAdminRole() {
        RoleRepresentation role = new RoleRepresentation();
        role.setName(username);
        acme().roles().create(role);
        String rm = acme().clients().findByClientId("realm-management").getFirst().getId();
        acme().roles().get(username)
                .addComposites(List.of(acme().clients().get(rm).roles().get("manage-users").toRepresentation()));
        return username;
    }

    String jdoeId() {
        return acme().users().searchByUsername("jdoe", true).getFirst().getId();
    }

    /**
     * A master user who may manage acme's users but not read its clients, like a narrowly scoped help desk admin;
     * named after this test's user, password equal to the name.
     */
    String createUserManager() {
        UserRepresentation user = new UserRepresentation();
        user.setUsername(username);
        user.setEnabled(true);
        user.setEmail(username + "@example.com");
        user.setFirstName("User");
        user.setLastName("Manager");
        user.setEmailVerified(true);
        CredentialRepresentation password = new CredentialRepresentation();
        password.setType(CredentialRepresentation.PASSWORD);
        password.setValue(username);
        password.setTemporary(false);
        user.setCredentials(List.of(password));
        master().users().create(user).close();
        String id = master().users().searchByUsername(username, true).getFirst().getId();
        master().users().get(id).roles().realmLevel().add(List.of(master().roles().get("mcp-admin").toRepresentation()));
        String acmeRealm = master().clients().findByClientId("acme-realm").getFirst().getId();
        master().users().get(id).roles().clientLevel(acmeRealm).add(List.of(
                master().clients().get(acmeRealm).roles().get("manage-users").toRepresentation(),
                master().clients().get(acmeRealm).roles().get("view-realm").toRepresentation()));
        return username;
    }

    @Test
    void userManagerIsAskedWhenTheAdminCheckCannotRead() {
        String role = createAdminRole();
        GroupRepresentation group = new GroupRepresentation();
        group.setName(username);
        acme().groups().add(group).close();
        String path = "/" + username;
        acme().groups().group(acme().getGroupByPath(path).getId()).roles().realmLevel()
                .add(List.of(acme().roles().get(role).toRepresentation()));
        String userId = jdoeId();
        McpStreamableTestClient client = McpClients.connected(createUserManager());

        client.when()
                .toolsCall("assignRealmRole",
                        Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "role", role), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains(UNCHECKED), text(response));
                            assertTrue(text(response).contains("confirm=true"), text(response));
                        })
                .toolsCall("addUserToGroup",
                        Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "path", path), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains(UNCHECKED), text(response));
                        })
                .thenAssertResults();
        assertTrue(acme().users().get(userId).roles().realmLevel().listAll().stream()
                .noneMatch(r -> r.getName().equals(role)));

        client.when()
                .toolsCall("assignRealmRole",
                        Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "role", role, "confirm", true),
                        response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();
        client.disconnect();
    }

    /** Keycloak hides a composite only from a caller who may not map it, and then refuses the grant itself. */
    @Test
    void viewerGrantingAnAdminRoleGetsKeycloaksForbidden() {
        String role = createAdminRole();

        McpClients.connected(McpClients.VIEWER_USER).when()
                .toolsCall("assignRealmRole",
                        Map.of("realm", "acme", "userId", jdoeId(), "expectedUsername", "jdoe", "role", role), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith(FORBIDDEN), text(response));
                        })
                .thenAssertResults();
    }

    @Test
    void viewerGrantingAnOrdinaryRoleGetsKeycloaksForbidden() {
        RoleRepresentation role = new RoleRepresentation();
        role.setName(username);
        acme().roles().create(role);

        McpClients.connected(McpClients.VIEWER_USER).when()
                .toolsCall("assignRealmRole",
                        Map.of("realm", "acme", "userId", jdoeId(), "expectedUsername", "jdoe", "role", username),
                        response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith(FORBIDDEN), text(response));
                        })
                .thenAssertResults();
    }

    @Test
    void viewerGetsTheSameForbiddenThroughAResource() {
        McpClients.connected(McpClients.VIEWER_USER).when()
                .resourcesRead("keycloak://realms/master")
                .withErrorAssert(error -> assertTrue(error.message().startsWith(FORBIDDEN), error.toString()))
                .send()
                .thenAssertResults();
    }

    @Test
    void failedExchangeAnswersWithItsErrorAndCallsNothing() {
        String token = McpClients.accessToken(McpClients.ADMIN_USER);
        McpStreamableTestClient client = McpAssured.newStreamableClient().setBearerToken(token).build().connect();
        // /mcp checks the signature and expiry only, so the token still opens it; the exchange then fails
        master().users().get(master().users().searchByUsername(McpClients.ADMIN_USER, true).getFirst().getId()).logout();

        client.when()
                .toolsCall("createUser", Map.of("realm", "acme", "username", username), response -> {
                    assertTrue(response.isError());
                    assertEquals("Token exchange at the issuer failed: invalid_request: Invalid token", text(response));
                    assertFalse(text(response).contains(token));
                })
                .thenAssertResults();

        assertTrue(acme().users().searchByUsername(username, true).isEmpty());
        assertEquals(List.of(), acme().getAdminEvents(List.of("CREATE"), null, null, null, null, null, List.of("USER"),
                null, null, 0, 10));
    }
}
