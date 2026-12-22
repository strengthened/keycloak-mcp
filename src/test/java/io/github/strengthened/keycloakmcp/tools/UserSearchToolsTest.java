package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.readTree;
import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.FederatedIdentityRepresentation;
import org.keycloak.representations.idm.IdentityProviderRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.UserRepresentation;
import org.keycloak.representations.userprofile.config.UPConfig;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/**
 * The field filters of searchUsers and countUsers, each test in its own throwaway realm: alice (verified, team
 * "red team", linked to corp as ext-1), bob (team blue), carol (disabled) and a client with a service account.
 */
@QuarkusTest
class UserSearchToolsTest {

    @Inject
    Keycloak keycloak;

    String realm;

    @BeforeEach
    void createRealm() {
        RealmRepresentation created = new RealmRepresentation();
        created.setRealm("tmp-usearch-" + UUID.randomUUID());
        created.setEnabled(true);
        keycloak.realms().create(created);
        realm = created.getRealm();

        UPConfig profile = kc().users().userProfile().getConfiguration();
        profile.setUnmanagedAttributePolicy(UPConfig.UnmanagedAttributePolicy.ENABLED);
        kc().users().userProfile().update(profile);

        IdentityProviderRepresentation corp = new IdentityProviderRepresentation();
        corp.setAlias("corp");
        corp.setProviderId("oidc");
        corp.setEnabled(true);
        corp.setConfig(Map.of("clientId", "x", "clientSecret", "y", "authorizationUrl", "https://corp.example.org/a",
                "tokenUrl", "https://corp.example.org/t"));
        kc().identityProviders().create(corp).close();

        String alice = createUser("alice", "Alice", "Liddell", true, true, "red team");
        createUser("bob", "Bob", "Builder", true, false, "blue");
        createUser("carol", "Carol", "Liddell", false, false, null);
        FederatedIdentityRepresentation link = new FederatedIdentityRepresentation();
        link.setIdentityProvider("corp");
        link.setUserId("ext-1");
        link.setUserName("alice.c");
        kc().users().get(alice).addFederatedIdentity("corp", link).close();

        ClientRepresentation service = new ClientRepresentation();
        service.setClientId("svc");
        service.setServiceAccountsEnabled(true);
        service.setPublicClient(false);
        kc().clients().create(service).close();
    }

    @AfterEach
    void deleteRealms() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith("tmp-usearch-"))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
    }

    RealmResource kc() {
        return keycloak.realm(realm);
    }

    String createUser(String username, String first, String last, boolean enabled, boolean verified, String team) {
        UserRepresentation user = new UserRepresentation();
        user.setUsername(username);
        user.setFirstName(first);
        user.setLastName(last);
        user.setEmail(username + "@example.org");
        user.setEnabled(enabled);
        user.setEmailVerified(verified);
        if (team != null) {
            user.singleAttribute("team", team);
        }
        return CreatedResponseUtil.getCreatedId(kc().users().create(user));
    }

    /** searchUsers must list exactly {@code usernames} and countUsers must answer as many. */
    void assertFound(McpStreamableTestClient client, Map<String, Object> filters, String... usernames) {
        Map<String, Object> args = new java.util.HashMap<>(filters);
        args.put("realm", realm);
        client.when()
                .toolsCall("searchUsers", args, response -> {
                    assertFalse(response.isError(), filters + ": " + text(response));
                    assertEquals(List.of(usernames), usernames(response), filters.toString());
                })
                .toolsCall("countUsers", args, response -> {
                    assertFalse(response.isError(), filters + ": " + text(response));
                    assertEquals(usernames.length, readTree(text(response)).get("count").asInt(), filters.toString());
                })
                .thenAssertResults();
    }

    private static List<String> usernames(ToolResponse response) {
        return StreamSupport.stream(readTree(text(response)).spliterator(), false)
                .map(user -> user.get("username").asText())
                .toList();
    }

    @Test
    void filtersByTheProfileFields() {
        McpStreamableTestClient client = McpClients.connected();

        assertFound(client, Map.of("username", "ali"), "alice");
        assertFound(client, Map.of("email", "bob@example.org"), "bob");
        assertFound(client, Map.of("firstName", "car"), "carol");
        assertFound(client, Map.of("lastName", "lidd"), "alice", "carol");
        assertFound(client, Map.of("lastName", "lidd", "exact", true));
        assertFound(client, Map.of("lastName", "liddell", "exact", true, "enabled", true), "alice");

        client.disconnect();
    }

    /** A field filter makes Keycloak include service accounts; these filters on their own must not. */
    @Test
    void enabledVerifiedAndDatesAloneListNoServiceAccount() {
        McpStreamableTestClient client = McpClients.connected();
        String today = LocalDate.now(ZoneOffset.UTC).minusDays(1).toString();

        assertFound(client, Map.of(), "alice", "bob", "carol");
        assertFound(client, Map.of("enabled", true), "alice", "bob");
        assertFound(client, Map.of("enabled", false), "carol");
        assertFound(client, Map.of("emailVerified", true), "alice");
        assertFound(client, Map.of("createdAfter", today), "alice", "bob", "carol");
        assertFound(client, Map.of("createdBefore", "2000-01-01"));
        assertFound(client, Map.of("search", "lidd", "enabled", true), "alice");

        client.disconnect();
    }

    @Test
    void filtersByAttributesAndIdentityProviderLink() {
        McpStreamableTestClient client = McpClients.connected();

        assertFound(client, Map.of("attributes", Map.of("team", "red team")), "alice");
        assertFound(client, Map.of("attributes", Map.of("team", "red")));
        assertFound(client, Map.of("attributes", Map.of("team", "red"), "exact", false), "alice");
        assertFound(client, Map.of("idpAlias", "corp"), "alice");
        assertFound(client, Map.of("idpAlias", "corp", "idpUserId", "ext-1"), "alice");
        assertFound(client, Map.of("idpAlias", "corp", "idpUserId", "ext-2"));

        client.disconnect();
    }

    @Test
    void refusesWhatKeycloakWouldIgnore() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("searchUsers", Map.of("realm", realm, "search", "a", "username", "bob"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).startsWith("search cannot be combined with"), text(response));
                })
                .toolsCall("countUsers", Map.of("realm", realm, "search", "a", "idpAlias", "corp"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).startsWith("search cannot be combined with"), text(response));
                })
                .toolsCall("searchUsers", Map.of("realm", realm, "attributes", Map.of("a:b", "x")), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("a:b"), text(response));
                })
                .toolsCall("searchUsers", Map.of("realm", realm, "createdAfter", "yesterday"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("createdAfter"), text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }
}
