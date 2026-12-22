package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.readTree;
import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.FederatedIdentityRepresentation;
import org.keycloak.representations.idm.IdentityProviderRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import com.fasterxml.jackson.databind.JsonNode;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/** Identity provider links in flag mode, in a throwaway realm with the provider corp and the users alice and bob. */
@QuarkusTest
class UserLinkToolsTest {

    @Inject
    Keycloak keycloak;

    String realm;
    String alice;
    String bob;

    @BeforeEach
    void createRealm() {
        RealmRepresentation created = new RealmRepresentation();
        created.setRealm("tmp-ulink-" + UUID.randomUUID());
        created.setEnabled(true);
        keycloak.realms().create(created);
        realm = created.getRealm();

        IdentityProviderRepresentation corp = new IdentityProviderRepresentation();
        corp.setAlias("corp");
        corp.setProviderId("oidc");
        corp.setEnabled(true);
        corp.setConfig(Map.of("clientId", "x", "clientSecret", "y", "authorizationUrl", "https://corp.example.org/a",
                "tokenUrl", "https://corp.example.org/t"));
        kc().identityProviders().create(corp).close();
        alice = createUser("alice");
        bob = createUser("bob");
    }

    @AfterEach
    void deleteRealms() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith("tmp-ulink-"))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
    }

    RealmResource kc() {
        return keycloak.realm(realm);
    }

    String createUser(String username) {
        UserRepresentation user = new UserRepresentation();
        user.setUsername(username);
        user.setEnabled(true);
        return CreatedResponseUtil.getCreatedId(kc().users().create(user));
    }

    Map<String, Object> args(String userId, String username, Object... keysAndValues) {
        Map<String, Object> args = new HashMap<>(
                Map.of("realm", realm, "userId", userId, "expectedUsername", username));
        for (int i = 0; i < keysAndValues.length; i += 2) {
            args.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return args;
    }

    Map<String, Object> link(String userId, String username, String externalUserId, boolean confirm) {
        return args(userId, username, "provider", "corp", "externalUserId", externalUserId, "externalUsername",
                username + ".c", "confirm", confirm);
    }

    void seedLink(String userId, String externalUserId) {
        FederatedIdentityRepresentation link = new FederatedIdentityRepresentation();
        link.setIdentityProvider("corp");
        link.setUserId(externalUserId);
        link.setUserName("seed");
        kc().users().get(userId).addFederatedIdentity("corp", link).close();
    }

    List<FederatedIdentityRepresentation> links(String userId) {
        return kc().users().get(userId).getFederatedIdentity();
    }

    @Test
    void linkListAndUnlinkAfterConfirmation() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("linkUserFederatedIdentity", link(alice, "alice", "ext-1", false), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("confirm"), text(response));
                })
                .thenAssertResults();
        assertEquals(0, links(alice).size());

        client.when()
                .toolsCall("linkUserFederatedIdentity", link(alice, "alice", "ext-1", true), response -> {
                    assertFalse(response.isError(), text(response));
                })
                .thenAssertResults();
        client.when()
                .toolsCall("listUserFederatedIdentities", Map.of("realm", realm, "userId", alice), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode links = readTree(text(response));
                    assertEquals(1, links.size(), text(response));
                    assertEquals("corp", links.get(0).get("identityProvider").asText());
                    assertEquals("ext-1", links.get(0).get("externalUserId").asText());
                    assertEquals("alice.c", links.get(0).get("externalUsername").asText());
                })
                .toolsCall("unlinkUserFederatedIdentity", args(alice, "alice", "provider", "corp"), response -> {
                    assertTrue(response.isError());
                })
                .thenAssertResults();
        assertEquals(1, links(alice).size());

        client.when()
                .toolsCall("unlinkUserFederatedIdentity",
                        args(alice, "alice", "provider", "corp", "confirm", true), response -> {
                            assertFalse(response.isError(), text(response));
                            assertEquals(0, readTree(text(response)).size(), text(response));
                        })
                .thenAssertResults();
        assertEquals(0, links(alice).size());

        client.disconnect();
    }

    /** Keycloak accepts an unknown provider and an external id another user holds; the tool must not. */
    @Test
    void linkRefusesAnUnknownProviderAndATakenExternalId() {
        seedLink(alice, "ext-1");
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("linkUserFederatedIdentity",
                        args(bob, "bob", "provider", "nope", "externalUserId", "e", "externalUsername", "n",
                                "confirm", true),
                        response -> {
                            assertTrue(response.isError());
                            assertEquals("Identity provider nope not found in realm " + realm, text(response));
                        })
                .toolsCall("linkUserFederatedIdentity", link(bob, "bob", "ext-1", true), response -> {
                    assertTrue(response.isError());
                    assertEquals("External user ext-1 of corp is already linked to user alice. Nothing was changed.",
                            text(response));
                })
                .toolsCall("linkUserFederatedIdentity", link(alice, "alice", "ext-2", true), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("User is already linked with provider"), text(response));
                })
                .toolsCall("unlinkUserFederatedIdentity",
                        args(bob, "bob", "provider", "corp", "confirm", true), response -> {
                            assertTrue(response.isError());
                            assertEquals("User bob has no link to corp", text(response));
                        })
                .thenAssertResults();
        assertEquals(0, links(bob).size());

        // a shorter id is another account
        client.when()
                .toolsCall("linkUserFederatedIdentity", link(bob, "bob", "ext", true), response -> {
                    assertFalse(response.isError(), text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }
}
