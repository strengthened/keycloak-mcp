package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.readTree;
import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.OrganizationRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import com.fasterxml.jackson.databind.JsonNode;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/**
 * The organization invitation tools in flag mode, each test in its own throwaway realm with organizations on and a
 * mailpit as its SMTP server.
 */
@QuarkusTest
class OrganizationInvitationToolsTest {

    static GenericContainer<?> mailpit;

    @Inject
    Keycloak keycloak;

    String realm;
    String org;

    @BeforeAll
    static void startMailpit() {
        mailpit = new GenericContainer<>(DockerImageName.parse("axllent/mailpit:v1.27")).withExposedPorts(1025, 8025);
        mailpit.start();
    }

    @AfterAll
    static void stopMailpit() {
        mailpit.stop();
    }

    @BeforeEach
    void createRealm() {
        RealmRepresentation created = new RealmRepresentation();
        created.setRealm("tmp-inv-" + UUID.randomUUID());
        created.setEnabled(true);
        created.setOrganizationsEnabled(true);
        String bridge = mailpit.getContainerInfo().getNetworkSettings().getNetworks().get("bridge").getIpAddress();
        created.setSmtpServer(Map.of("host", bridge, "port", "1025", "from", "kc@example.test"));
        keycloak.realms().create(created);
        realm = created.getRealm();
        OrganizationRepresentation acme = new OrganizationRepresentation();
        acme.setName("Acme");
        acme.setEnabled(true);
        org = CreatedResponseUtil.getCreatedId(kc().organizations().create(acme));
    }

    @AfterEach
    void deleteRealms() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith("tmp-inv-"))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
    }

    RealmResource kc() {
        return keycloak.realm(realm);
    }

    /** Invites through the admin client, bypassing the tools. */
    void seedInvitation(String email, String firstName, String lastName) {
        kc().organizations().get(org).members().inviteUser(email, firstName, lastName).close();
    }

    void setInvitationLifespan(int seconds) {
        RealmRepresentation patch = new RealmRepresentation();
        patch.setActionTokenGeneratedByAdminLifespan(seconds);
        kc().update(patch);
    }

    Map<String, Object> args(Object... keysAndValues) {
        Map<String, Object> args = new HashMap<>(Map.of("realm", realm, "organization", "Acme"));
        for (int i = 0; i < keysAndValues.length; i += 2) {
            args.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return args;
    }

    @Test
    void listOrganizationInvitationsFiltersByStatusEmailAndSearch() throws InterruptedException {
        setInvitationLifespan(1);
        seedInvitation("old@example.org", null, null);
        setInvitationLifespan(43200);
        seedInvitation("nia@example.org", "Nia", "Two");
        seedInvitation("bob@example.org", null, null);
        Thread.sleep(2000);
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listOrganizationInvitations", args(), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals(3, readTree(text(response)).size(), text(response));
                })
                .toolsCall("listOrganizationInvitations", args("status", "EXPIRED"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode invitations = readTree(text(response));
                    assertEquals(1, invitations.size(), text(response));
                    assertEquals("old@example.org", invitations.get(0).get("email").asText());
                    assertEquals("EXPIRED", invitations.get(0).get("status").asText());
                })
                .toolsCall("listOrganizationInvitations", args("status", "PENDING"), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals(2, readTree(text(response)).size(), text(response));
                })
                .toolsCall("listOrganizationInvitations", args("email", "NIA@example.org"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode invitation = readTree(text(response)).get(0);
                    assertEquals("Nia", invitation.get("firstName").asText(), text(response));
                    assertEquals("Two", invitation.get("lastName").asText());
                    Instant sent = Instant.parse(invitation.get("sentAt").asText());
                    Instant expires = Instant.parse(invitation.get("expiresAt").asText());
                    assertEquals(43200, expires.getEpochSecond() - sent.getEpochSecond(), text(response));
                    assertTrue(invitation.hasNonNull("id"));
                })
                .toolsCall("listOrganizationInvitations", args("search", "bo"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode invitations = readTree(text(response));
                    assertEquals(1, invitations.size(), text(response));
                    assertEquals("bob@example.org", invitations.get(0).get("email").asText());
                })
                .toolsCall("listOrganizationInvitations", args("first", 1, "max", 1), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals(1, readTree(text(response)).size(), text(response));
                })
                .toolsCall("listOrganizationInvitations", args("status", "pending"), response -> {
                    assertTrue(response.isError(), text(response));
                })
                .toolsCall("listOrganizationInvitations", args("organization", "Nope"), response -> {
                    assertTrue(response.isError(), text(response));
                    assertEquals("Organization Nope not found in realm " + realm, text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }
}
