package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.readTree;
import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
import org.keycloak.representations.idm.UserRepresentation;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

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

    @BeforeEach
    void emptyInbox() throws IOException, InterruptedException {
        HttpClient.newHttpClient().send(HttpRequest.newBuilder(mailpitApi("messages")).DELETE().build(),
                HttpResponse.BodyHandlers.discarding());
    }

    static URI mailpitApi(String path) {
        return URI.create("http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(8025) + "/api/v1/" + path);
    }

    /** The recipients of every email mailpit holds. */
    static List<String> recipients() throws IOException, InterruptedException {
        JsonNode inbox = new ObjectMapper().readTree(HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(mailpitApi("messages")).build(), HttpResponse.BodyHandlers.ofString())
                .body());
        List<String> to = new ArrayList<>();
        inbox.get("messages").forEach(message -> to.add(message.at("/To/0/Address").asText()));
        return to;
    }

    /** The id of the invitation Keycloak lists for the email. */
    String invitationId(String email) {
        return kc().organizations().get(org).invitations().list(null, email, 0, 1)
                .getFirst().getId();
    }

    String createUser(String username, String email) {
        UserRepresentation user = new UserRepresentation();
        user.setUsername(username);
        user.setEmail(email);
        user.setEnabled(true);
        return CreatedResponseUtil.getCreatedId(kc().users().create(user));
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

    @Test
    void inviteOrganizationMemberByEmailReturnsThePendingInvitationAndSendsTheEmail() throws Exception {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("inviteOrganizationMember", args("email", "Dana@Example.org", "firstName", "Dana",
                        "lastName", "Doe"), response -> {
                            assertFalse(response.isError(), text(response));
                            JsonNode invitation = readTree(text(response));
                            assertEquals("dana@example.org", invitation.get("email").asText(), text(response));
                            assertEquals("Dana", invitation.get("firstName").asText());
                            assertEquals("PENDING", invitation.get("status").asText());
                            assertTrue(invitation.hasNonNull("id"));
                        })
                .thenAssertResults();
        client.when()
                .toolsCall("listOrganizationInvitations", args(), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals(1, readTree(text(response)).size(), text(response));
                })
                .thenAssertResults();

        client.disconnect();
        assertEquals(List.of("dana@example.org"), recipients());
    }

    @Test
    void inviteOrganizationMemberByUserIdInvitesTheUsersEmail() throws Exception {
        String bob = createUser("bob", "bob@example.org");
        String carol = createUser("carol", null);
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("inviteOrganizationMember", args("userId", bob, "expectedUsername", "alice"), response -> {
                    assertTrue(response.isError());
                    assertEquals("User " + bob + " in realm " + realm + " is bob, not alice. Nothing was changed.",
                            text(response));
                })
                .toolsCall("inviteOrganizationMember", args("userId", carol, "expectedUsername", "carol"), response -> {
                    assertTrue(response.isError());
                    assertEquals("User carol (" + carol + ") has no email address, so it cannot be invited."
                            + " Nothing was sent.", text(response));
                })
                .thenAssertResults();
        assertEquals(List.of(), recipients());
        client.when()
                .toolsCall("inviteOrganizationMember", args("userId", bob, "expectedUsername", "bob"), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals("bob@example.org", readTree(text(response)).get("email").asText(), text(response));
                })
                .thenAssertResults();

        client.disconnect();
        assertEquals(List.of("bob@example.org"), recipients());
    }

    @Test
    void inviteOrganizationMemberRefusesBadArgumentsAndPassesKeycloakRefusalsOn() throws Exception {
        String member = createUser("mem", "mem@example.org");
        kc().organizations().get(org).members().addMember(member).close();
        seedInvitation("pending@example.org", null, null);
        emptyInbox();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("inviteOrganizationMember", args("email", "nia@example.org", "firstName", "Nia"),
                        response -> {
                            assertTrue(response.isError());
                            assertEquals("Give both firstName and lastName, or neither. Nothing was sent.",
                                    text(response));
                        })
                .toolsCall("inviteOrganizationMember", args("email", "x@example.org", "userId", member,
                        "expectedUsername", "mem"), response -> {
                            assertTrue(response.isError());
                            assertEquals("Give either email or userId, not both. Nothing was sent.", text(response));
                        })
                .toolsCall("inviteOrganizationMember", args(), response -> {
                    assertTrue(response.isError());
                    assertEquals("Give either email or userId, not both. Nothing was sent.", text(response));
                })
                .toolsCall("inviteOrganizationMember", args("userId", member), response -> {
                    assertTrue(response.isError());
                    assertEquals("Give expectedUsername with userId. Nothing was sent.", text(response));
                })
                .toolsCall("inviteOrganizationMember", args("email", "mem@example.org"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).endsWith("User already a member of the organization"), text(response));
                })
                .toolsCall("inviteOrganizationMember", args("email", "pending@example.org"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).endsWith("User already has a pending invitation"), text(response));
                })
                .toolsCall("inviteOrganizationMember", args("email", "c@example.org", "clientId", "nope"),
                        response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).endsWith("Client doesn't exist"), text(response));
                        })
                .toolsCall("inviteOrganizationMember", Map.of("realm", "master", "organization", "Acme", "email",
                        "m@example.org"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith("inviteOrganizationMember is refused for the master"
                                    + " realm"), text(response));
                        })
                .thenAssertResults();
        assertEquals(List.of(), recipients());
        client.when()
                .toolsCall("inviteOrganizationMember", args("email", "c@example.org", "clientId", "account-console"),
                        response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();

        client.disconnect();
        assertEquals(List.of("c@example.org"), recipients());
    }

    @Test
    void inviteOrganizationMemberWithoutSmtpPointsAtTheSmtpSettings() {
        RealmRepresentation patch = new RealmRepresentation();
        patch.setSmtpServer(Map.of());
        kc().update(patch);
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("inviteOrganizationMember", args("email", "dana@example.org"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).endsWith("Failed to send invite email. Check the realm's SMTP"
                            + " settings with testSmtpSettings."), text(response));
                })
                .toolsCall("listOrganizationInvitations", args(), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals(0, readTree(text(response)).size(), text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void resendOrganizationInvitationReplacesTheInvitation() throws Exception {
        seedInvitation("dana@example.org", "Dana", "Doe");
        String first = invitationId("dana@example.org");
        emptyInbox();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("resendOrganizationInvitation", args("invitation", "dana@example.org"), response -> {
                    assertFalse(response.isError(), text(response));
                    assertTrue(text(response).contains("old id " + first), text(response));
                })
                .thenAssertResults();
        String second = invitationId("dana@example.org");
        assertFalse(first.equals(second));
        client.when()
                .toolsCall("resendOrganizationInvitation", args("invitation", second), response -> {
                    assertFalse(response.isError(), text(response));
                    assertTrue(text(response).startsWith("Resent the invitation for dana@example.org to organization"
                            + " Acme (" + org + ") in realm " + realm + "; the new id is "), text(response));
                })
                .toolsCall("resendOrganizationInvitation", Map.of("realm", "master", "organization", "Acme",
                        "invitation", "x"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith("resendOrganizationInvitation is refused for the"
                                    + " master realm"), text(response));
                        })
                .thenAssertResults();
        client.when()
                .toolsCall("listOrganizationInvitations", args(), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode invitations = readTree(text(response));
                    assertEquals(1, invitations.size(), text(response));
                    assertEquals("Dana", invitations.get(0).get("firstName").asText());
                    assertFalse(second.equals(invitations.get(0).get("id").asText()), text(response));
                })
                .thenAssertResults();

        client.disconnect();
        assertEquals(List.of("dana@example.org", "dana@example.org"), recipients());
    }

    @Test
    void resendOrganizationInvitationPassesTheDisabledOrganizationRefusalOn() {
        seedInvitation("dana@example.org", null, null);
        OrganizationRepresentation acme = kc().organizations().get(org).toRepresentation();
        acme.setEnabled(false);
        kc().organizations().get(org).update(acme).close();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("resendOrganizationInvitation", args("invitation", "dana@example.org"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).endsWith("Organization is disabled"), text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void revokeOrganizationInvitationNeedsConfirmation() {
        seedInvitation("dana@example.org", null, null);
        String id = invitationId("dana@example.org");
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("revokeOrganizationInvitation", args("invitation", "dana@example.org"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("confirm=true"), text(response));
                })
                .toolsCall("revokeOrganizationInvitation", args("invitation", "nope@example.org", "confirm", true),
                        response -> {
                            assertTrue(response.isError());
                            assertEquals("Invitation nope@example.org not found in organization Acme (" + org + ")"
                                    + " in realm " + realm, text(response));
                        })
                .toolsCall("revokeOrganizationInvitation", args("invitation", UUID.randomUUID().toString(), "confirm",
                        true), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith("Invitation "), text(response));
                            assertTrue(text(response).endsWith(" not found in organization Acme (" + org + ") in realm "
                                    + realm), text(response));
                        })
                .toolsCall("revokeOrganizationInvitation", Map.of("realm", "master", "organization", "Acme",
                        "invitation", "x", "confirm", true), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith("revokeOrganizationInvitation is refused for the"
                                    + " master realm"), text(response));
                        })
                .thenAssertResults();
        assertEquals(1, kc().organizations().get(org).invitations().list().size());
        client.when()
                .toolsCall("revokeOrganizationInvitation", args("invitation", id, "confirm", true), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals("Revoked the invitation for dana@example.org to organization Acme (" + org + ") in"
                            + " realm " + realm + "; its link no longer works", text(response));
                })
                .thenAssertResults();

        client.disconnect();
        assertEquals(0, kc().organizations().get(org).invitations().list().size());
    }
}
