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
import java.util.function.Consumer;
import java.util.stream.StreamSupport;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import com.fasterxml.jackson.databind.JsonNode;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/** The username, email verification and required actions of createUser and updateUser, in a throwaway realm. */
@QuarkusTest
class UserProfileToolsTest {

    @Inject
    Keycloak keycloak;

    String realm;
    String bob;

    @BeforeEach
    void createRealm() {
        RealmRepresentation created = new RealmRepresentation();
        created.setRealm("tmp-uprof-" + UUID.randomUUID());
        created.setEnabled(true);
        keycloak.realms().create(created);
        realm = created.getRealm();

        UserRepresentation user = new UserRepresentation();
        user.setUsername("bob");
        user.setEmail("bob@example.org");
        user.setFirstName("Bob");
        user.setLastName("Builder");
        user.setEnabled(true);
        bob = CreatedResponseUtil.getCreatedId(kc().users().create(user));
    }

    @AfterEach
    void deleteRealms() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith("tmp-uprof-"))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
    }

    RealmResource kc() {
        return keycloak.realm(realm);
    }

    UserRepresentation bob() {
        return kc().users().get(bob).toRepresentation();
    }

    void settings(Consumer<RealmRepresentation> change) {
        RealmRepresentation patch = new RealmRepresentation();
        patch.setRealm(realm);
        change.accept(patch);
        kc().update(patch);
    }

    Map<String, Object> args(Object... keysAndValues) {
        Map<String, Object> args = new HashMap<>(Map.of("realm", realm, "userId", bob, "expectedUsername", "bob"));
        for (int i = 0; i < keysAndValues.length; i += 2) {
            args.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return args;
    }

    private static List<String> texts(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).map(JsonNode::asText).sorted().toList();
    }

    @Test
    void updateUserSetsEmailVerifiedAndReplacesRequiredActions() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("updateUser",
                        args("emailVerified", true, "requiredActions", List.of("UPDATE_PASSWORD", "VERIFY_EMAIL")),
                        response -> {
                            assertFalse(response.isError(), text(response));
                            JsonNode user = readTree(text(response));
                            assertTrue(user.get("emailVerified").asBoolean(), text(response));
                            assertEquals(List.of("UPDATE_PASSWORD", "VERIFY_EMAIL"),
                                    texts(user.get("requiredActions")));
                        })
                .thenAssertResults();
        client.when()
                .toolsCall("updateUser", args("requiredActions", List.of("CONFIGURE_TOTP")), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals(List.of("CONFIGURE_TOTP"), texts(readTree(text(response)).get("requiredActions")));
                })
                .thenAssertResults();
        client.when()
                .toolsCall("updateUser", args("requiredActions", List.of("CONFIGURE_TOTP", "NOPE")), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).startsWith("Not an enabled required action of realm " + realm + ": NOPE"),
                            text(response));
                })
                .thenAssertResults();
        assertEquals(List.of("CONFIGURE_TOTP"), bob().getRequiredActions());
        assertTrue(bob().isEmailVerified(), "left unchanged when not supplied");

        client.when()
                .toolsCall("updateUser", args("requiredActions", List.of(), "emailVerified", false), response -> {
                    assertFalse(response.isError(), text(response));
                })
                .thenAssertResults();
        assertEquals(List.of(), bob().getRequiredActions());
        assertFalse(bob().isEmailVerified());

        client.disconnect();
    }

    /** An action the realm has since disabled can stay on the user while others are added. */
    @Test
    void updateUserKeepsADisabledActionTheUserAlreadyHas() {
        UserRepresentation user = bob();
        user.setRequiredActions(List.of("UPDATE_PASSWORD"));
        kc().users().get(bob).update(user);
        var action = kc().flows().getRequiredAction("UPDATE_PASSWORD");
        action.setEnabled(false);
        kc().flows().updateRequiredAction("UPDATE_PASSWORD", action);
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("updateUser", args("requiredActions", List.of("UPDATE_PASSWORD", "VERIFY_EMAIL")),
                        response -> {
                            assertFalse(response.isError(), text(response));
                            assertEquals(List.of("UPDATE_PASSWORD", "VERIFY_EMAIL"),
                                    texts(readTree(text(response)).get("requiredActions")));
                        })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void updateUserRenamesOnlyWhenTheRealmAllowsIt() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("updateUser", args("username", "robert"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("editUsernameAllowed"), text(response));
                })
                .toolsCall("updateUser", args("username", "BOB", "firstName", "Rob"), response -> {
                    assertFalse(response.isError(), "the same name is no rename: " + text(response));
                })
                .thenAssertResults();
        assertEquals("bob", bob().getUsername());

        settings(patch -> patch.setEditUsernameAllowed(true));
        client.when()
                .toolsCall("updateUser", args("username", "robert"), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals("robert", readTree(text(response)).get("username").asText());
                })
                .thenAssertResults();

        // from here on Keycloak shows the email address as the username
        settings(patch -> patch.setRegistrationEmailAsUsername(true));
        client.when()
                .toolsCall("updateUser", args("expectedUsername", "bob@example.org", "username", "bobby"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("uses the email address as the username"), text(response));
                })
                .thenAssertResults();
        assertEquals("bob@example.org", bob().getUsername());

        client.disconnect();
    }

    @Test
    void updateUserRemovesAnAttributeGivenAnEmptyList() {
        UserRepresentation user = bob();
        var profile = kc().users().userProfile().getConfiguration();
        profile.setUnmanagedAttributePolicy(
                org.keycloak.representations.userprofile.config.UPConfig.UnmanagedAttributePolicy.ENABLED);
        kc().users().userProfile().update(profile);
        user.setAttributes(new HashMap<>(Map.of("a", List.of("1"), "b", List.of("2"))));
        kc().users().get(bob).update(user);
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("updateUser", args("attributes", Map.of("a", List.of())), response -> {
                    assertFalse(response.isError(), text(response));
                })
                .thenAssertResults();
        assertEquals(Map.of("b", List.of("2")), bob().getAttributes());

        client.disconnect();
    }

    @Test
    void createUserSetsEmailVerifiedAndRequiredActions() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("createUser", Map.of("realm", realm, "username", "dave", "emailVerified", true,
                        "requiredActions", List.of("CONFIGURE_TOTP")), response -> {
                            assertFalse(response.isError(), text(response));
                            JsonNode user = readTree(text(response));
                            assertTrue(user.get("emailVerified").asBoolean(), text(response));
                            assertEquals(List.of("CONFIGURE_TOTP"), texts(user.get("requiredActions")));
                        })
                .toolsCall("createUser", Map.of("realm", realm, "username", "erin", "requiredActions",
                        List.of("NOPE")), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("NOPE"), text(response));
                        })
                .thenAssertResults();
        assertTrue(kc().users().searchByUsername("erin", true).isEmpty());

        client.disconnect();
    }
}
