package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.instant;
import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.FakeSmtp;
import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/** The user helpdesk tools in flag mode, each test in its own throwaway realm with alice (password) and bob (none). */
@QuarkusTest
class UserHelpdeskToolsTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final String PREFIX = "tmp-uh-";

    @Inject
    Keycloak keycloak;

    @ConfigProperty(name = "quarkus.keycloak.admin-client.server-url")
    String serverUrl;

    String realm;
    String alice;
    String bob;

    @BeforeEach
    void createRealm() {
        RealmRepresentation created = new RealmRepresentation();
        created.setRealm(PREFIX + UUID.randomUUID());
        created.setEnabled(true);
        created.setUsers(List.of(user("alice", "alice@example.org", "alice"), user("bob", "bob@example.org", null)));
        keycloak.realms().create(created);
        realm = created.getRealm();
        alice = id("alice");
        bob = id("bob");
    }

    @AfterEach
    void deleteRealms() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith(PREFIX))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
    }

    static UserRepresentation user(String username, String email, String password) {
        UserRepresentation user = new UserRepresentation();
        user.setUsername(username);
        user.setEmail(email);
        user.setFirstName(username);
        user.setLastName("Test");
        user.setEmailVerified(true);
        user.setEnabled(true);
        if (password != null) {
            CredentialRepresentation credential = new CredentialRepresentation();
            credential.setType(CredentialRepresentation.PASSWORD);
            credential.setValue(password);
            credential.setTemporary(false);
            user.setCredentials(List.of(credential));
        }
        return user;
    }

    RealmResource kc() {
        return keycloak.realm(realm);
    }

    String id(String username) {
        return kc().users().search(username, true).getFirst().getId();
    }

    List<CredentialRepresentation> credentials(String userId) {
        return kc().users().get(userId).credentials();
    }

    Map<String, Object> args(Object... pairs) {
        Map<String, Object> args = new HashMap<>(Map.of("realm", realm));
        for (int i = 0; i < pairs.length; i += 2) {
            args.put((String) pairs[i], pairs[i + 1]);
        }
        return args;
    }

    static void call(String tool, Map<String, Object> args, Consumer<ToolResponse> check) {
        McpStreamableTestClient client = McpClients.connected();
        client.when().toolsCall(tool, args, check).thenAssertResults();
        client.disconnect();
    }

    static JsonNode json(ToolResponse response) {
        try {
            return JSON.readTree(text(response));
        } catch (Exception e) {
            throw new AssertionError(text(response), e);
        }
    }

    static Consumer<ToolResponse> ok(Consumer<JsonNode> check) {
        return response -> {
            assertFalse(response.isError(), text(response));
            check.accept(json(response));
        };
    }

    static Consumer<ToolResponse> okText(String... parts) {
        return response -> {
            assertFalse(response.isError(), text(response));
            for (String part : parts) {
                assertTrue(text(response).contains(part), part + " missing in: " + text(response));
            }
        };
    }

    static Consumer<ToolResponse> error(String... parts) {
        return response -> {
            assertTrue(response.isError(), text(response));
            for (String part : parts) {
                assertTrue(text(response).contains(part), part + " missing in: " + text(response));
            }
        };
    }

    // Credentials

    @Test
    void listsCredentialsWithoutTheirData() {
        String passwordId = credentials(alice).getFirst().getId();

        call("listUserCredentials", args("userId", alice), ok(list -> {
            assertEquals(1, list.size(), list.toString());
            JsonNode password = list.get(0);
            assertEquals(passwordId, password.path("id").asText());
            assertEquals("password", password.path("type").asText());
            assertTrue(instant(password.path("createdDate")).isBefore(Instant.now()), password.toString());
            assertFalse(password.has("credentialData"), password.toString());
            assertFalse(password.has("secretData"), password.toString());
        }));
    }

    /** A user with a password and the OTP devices phone and tablet, in that order; returns the user id. */
    String userWithOtpDevices() {
        UserRepresentation user = user("carl", "carl@example.org", "carl");
        user.setCredentials(List.of(user.getCredentials().getFirst(), otp("phone", "abcdefghijklmnopqrst"),
                otp("tablet", "abcdefghijklmnopqrsu")));
        kc().users().create(user).close();
        return id("carl");
    }

    static CredentialRepresentation otp(String label, String secret) {
        CredentialRepresentation otp = new CredentialRepresentation();
        otp.setType("otp");
        otp.setUserLabel(label);
        otp.setSecretData("{\"value\":\"" + secret + "\"}");
        otp.setCredentialData(
                "{\"subType\":\"totp\",\"digits\":6,\"period\":30,\"algorithm\":\"HmacSHA1\",\"counter\":0}");
        return otp;
    }

    List<String> order(String userId) {
        return credentials(userId).stream()
                .map(c -> c.getUserLabel() == null ? c.getType() : c.getUserLabel())
                .toList();
    }

    String credentialId(String userId, String name) {
        return credentials(userId).stream()
                .filter(c -> name.equals(c.getUserLabel() == null ? c.getType() : c.getUserLabel()))
                .findFirst().orElseThrow().getId();
    }

    @Test
    void setsACredentialLabel() {
        String carl = userWithOtpDevices();
        String phone = credentialId(carl, "phone");

        call("setUserCredentialLabel",
                args("userId", carl, "expectedUsername", "carl", "credentialId", phone, "label", "work phone"),
                ok(credential -> assertEquals("work phone", credential.path("userLabel").asText())));
        call("setUserCredentialLabel",
                args("userId", carl, "expectedUsername", "carl", "credentialId", phone, "label", "tablet"),
                error("User carl already has a device labelled tablet"));
        call("setUserCredentialLabel",
                args("userId", carl, "expectedUsername", "carl", "credentialId", "nope", "label", "x"),
                error("Credential nope not found for user carl"));
        call("setUserCredentialLabel",
                args("userId", carl, "expectedUsername", "carl", "credentialId", phone, "label", " "),
                error("label"));

        assertEquals(List.of("password", "work phone", "tablet"), order(carl));
    }

    @Test
    void movesACredentialFirstAndAfterAnother() {
        String carl = userWithOtpDevices();
        String password = credentialId(carl, "password");
        String phone = credentialId(carl, "phone");
        String tablet = credentialId(carl, "tablet");

        call("moveUserCredential", args("userId", carl, "expectedUsername", "carl", "credentialId", tablet),
                ok(list -> assertEquals(tablet, list.get(0).path("id").asText(), list.toString())));
        assertEquals(List.of("tablet", "password", "phone"), order(carl));

        call("moveUserCredential", args("userId", carl, "expectedUsername", "carl", "credentialId", password,
                "afterCredentialId", phone),
                ok(list -> assertEquals(password, list.get(2).path("id").asText(), list.toString())));
        assertEquals(List.of("tablet", "phone", "password"), order(carl));
    }

    /** Keycloak answers 204 and moves nothing for an unknown afterCredentialId. */
    @Test
    void moveRefusesIdsTheUserDoesNotHave() {
        String carl = userWithOtpDevices();
        String phone = credentialId(carl, "phone");
        String alices = credentials(alice).getFirst().getId();

        call("moveUserCredential", args("userId", carl, "expectedUsername", "carl", "credentialId", phone,
                "afterCredentialId", alices), error("Credential " + alices + " not found for user carl"));
        call("moveUserCredential", args("userId", carl, "expectedUsername", "carl", "credentialId", alices),
                error("Credential " + alices + " not found for user carl"));
        call("moveUserCredential", args("userId", carl, "expectedUsername", "carl", "credentialId", phone,
                "afterCredentialId", phone), error("after itself"));

        assertEquals(List.of("password", "phone", "tablet"), order(carl));
    }

    @Test
    void credentialLabelAndOrderAreRefusedForMaster() {
        call("setUserCredentialLabel", Map.of("realm", "master", "userId", alice, "expectedUsername", "alice",
                "credentialId", "x", "label", "y"), error("refused for the master realm"));
        call("moveUserCredential", Map.of("realm", "master", "userId", alice, "expectedUsername", "alice",
                "credentialId", "x"), error("refused for the master realm"));
    }

    @Test
    void listsNoCredentialsForAUserWithout() {
        call("listUserCredentials", args("userId", bob), ok(list -> assertEquals(0, list.size(), list.toString())));
    }

    @Test
    void deletesACredentialWithConfirm() {
        String passwordId = credentials(alice).getFirst().getId();

        call("deleteUserCredential", args("userId", alice, "expectedUsername", "alice", "credentialId", passwordId,
                "confirm", true), okText("password", passwordId, "alice"));

        assertTrue(credentials(alice).isEmpty());
    }

    @Test
    void unknownCredentialChangesNothing() {
        call("deleteUserCredential", args("userId", alice, "expectedUsername", "alice", "credentialId", "nope",
                "confirm", true),
                error("Credential nope not found for user alice in realm " + realm,
                        "Nothing was changed"));

        assertEquals(1, credentials(alice).size());
    }

    @Test
    void deleteWithoutConfirmIsRefused() {
        String passwordId = credentials(alice).getFirst().getId();

        call("deleteUserCredential", args("userId", alice, "expectedUsername", "alice", "credentialId", passwordId),
                error("confirm=true"));

        assertEquals(1, credentials(alice).size());
    }

    @Test
    void deleteForAnotherUsernameIsRefused() {
        String passwordId = credentials(alice).getFirst().getId();

        call("deleteUserCredential", args("userId", alice, "expectedUsername", "bob", "credentialId", passwordId,
                "confirm", true), error("is alice, not bob"));

        assertEquals(1, credentials(alice).size());
    }

    @Test
    void deleteInMasterIsRefused() {
        call("deleteUserCredential", Map.of("realm", "master", "userId", alice, "expectedUsername", "alice",
                "credentialId", "x", "confirm", true), error("refused for the master realm"));
    }

    // Action emails

    void useSmtp(FakeSmtp smtp) throws Exception {
        RealmRepresentation settings = kc().toRepresentation();
        settings.setSmtpServer(Map.of("host", FakeSmtp.host(), "port", String.valueOf(smtp.port()),
                "from", "keycloak@example.org"));
        kc().update(settings);
    }

    @Test
    void sendsTheActionsEmailWithTheLifespanGiven() throws Exception {
        try (FakeSmtp smtp = new FakeSmtp()) {
            useSmtp(smtp);

            call("sendActionsEmail", args("userId", alice, "expectedUsername", "alice", "actions",
                    List.of("UPDATE_PASSWORD"), "lifespanSeconds", 600),
                    okText("UPDATE_PASSWORD", "alice@example.org", "alice", "600 seconds"));

            FakeSmtp.Message message = smtp.awaitMessage(Duration.ofSeconds(10));
            assertEquals(List.of("<alice@example.org>"), message.recipients());
            assertTrue(message.data().contains("10 minutes"), message.data());
        }
    }

    @Test
    void omittedLifespanNamesTheRealmDefault() throws Exception {
        try (FakeSmtp smtp = new FakeSmtp()) {
            useSmtp(smtp);

            call("sendActionsEmail", args("userId", alice, "expectedUsername", "alice", "actions",
                    List.of("VERIFY_EMAIL")), okText("VERIFY_EMAIL", "43200 seconds"));

            smtp.awaitMessage(Duration.ofSeconds(10));
        }
    }

    @Test
    void withoutSmtpTheEmailFailsNamingTheSmtpSettings() {
        call("sendActionsEmail", args("userId", alice, "expectedUsername", "alice", "actions",
                List.of("UPDATE_PASSWORD")), error("SMTP", "Nothing was sent"));
    }

    @Test
    void unknownOrDisabledActionsAreRefusedBeforeSending() {
        call("sendActionsEmail", args("userId", alice, "expectedUsername", "alice", "actions", List.of("NOPE")),
                error("NOPE", "UPDATE_PASSWORD", "Nothing was sent"));
        // A fresh realm registers TERMS_AND_CONDITIONS disabled
        call("sendActionsEmail", args("userId", alice, "expectedUsername", "alice", "actions",
                List.of("UPDATE_PASSWORD", "TERMS_AND_CONDITIONS")), error("TERMS_AND_CONDITIONS", "Nothing was sent"));
    }

    @Test
    void aUserWithoutEmailIsRefused() {
        UserRepresentation updated = kc().users().get(bob).toRepresentation();
        updated.setEmail("");
        kc().users().get(bob).update(updated);

        call("sendActionsEmail", args("userId", bob, "expectedUsername", "bob", "actions", List.of("UPDATE_PASSWORD")),
                error("bob", "no email address", "Nothing was sent"));
    }

    @Test
    void aRedirectWithoutClientIsRefused() {
        call("sendActionsEmail", args("userId", alice, "expectedUsername", "alice", "actions",
                List.of("UPDATE_PASSWORD"), "redirectUri", "https://app.example.org/"),
                error("redirectUri needs clientId", "Nothing was sent"));
    }

    @Test
    void emptyActionsAreRefused() {
        call("sendActionsEmail", args("userId", alice, "expectedUsername", "alice", "actions", List.of()),
                response -> assertTrue(response.isError(), text(response)));
    }

    @Test
    void sendInMasterIsRefused() {
        call("sendActionsEmail", Map.of("realm", "master", "userId", alice, "expectedUsername", "alice", "actions",
                List.of("UPDATE_PASSWORD")), error("refused for the master realm"));
    }

    // Lockouts

    void protect() {
        RealmRepresentation settings = kc().toRepresentation();
        settings.setBruteForceProtected(true);
        settings.setFailureFactor(2);
        settings.setPermanentLockout(false);
        settings.setWaitIncrementSeconds(60);
        settings.setMaxFailureWaitSeconds(900);
        kc().update(settings);
    }

    /** Two failed password grants through the realm's admin-cli, then waits until Keycloak counted them. */
    void lockOut(String username, String userId) throws Exception {
        try (HttpClient http = HttpClient.newHttpClient()) {
            for (int i = 0; i < 2; i++) {
                http.send(HttpRequest.newBuilder(URI.create(serverUrl + "/realms/" + realm
                        + "/protocol/openid-connect/token"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("grant_type=password&client_id=admin-cli&username="
                                + username + "&password=wrong"))
                        .build(), HttpResponse.BodyHandlers.discarding());
            }
        }
        Instant deadline = Instant.now().plusSeconds(5);
        while (!Boolean.TRUE.equals(status(userId).get("disabled"))) {
            assertTrue(Instant.now().isBefore(deadline), "not locked out: " + status(userId));
            Thread.sleep(100);
        }
    }

    Map<String, Object> status(String userId) {
        return kc().attackDetection().bruteForceUserStatus(userId);
    }

    void giveBobAPassword() {
        CredentialRepresentation password = new CredentialRepresentation();
        password.setType(CredentialRepresentation.PASSWORD);
        password.setValue("bob");
        password.setTemporary(false);
        kc().users().get(bob).resetPassword(password);
    }

    @Test
    void showsALockoutAfterRepeatedFailures() throws Exception {
        protect();
        lockOut("alice", alice);

        call("getUserLockout", args("userId", alice), ok(lockout -> {
            assertTrue(lockout.path("bruteForceProtected").asBoolean(), lockout.toString());
            assertTrue(lockout.path("lockedOut").asBoolean(), lockout.toString());
            assertEquals(2, lockout.path("numFailures").asInt(), lockout.toString());
            assertTrue(instant(lockout.path("lastFailure")).isBefore(Instant.now()), lockout.toString());
            assertFalse(lockout.path("lastIpFailure").isNull(), lockout.toString());
            assertTrue(instant(lockout.path("lockedUntil")).isAfter(Instant.now()), lockout.toString());
        }));
    }

    @Test
    void aRealmWithoutProtectionSaysSo() {
        call("getUserLockout", args("userId", alice), ok(lockout -> {
            assertFalse(lockout.path("bruteForceProtected").asBoolean(), lockout.toString());
            assertFalse(lockout.path("lockedOut").asBoolean(), lockout.toString());
            assertEquals(0, lockout.path("numFailures").asInt(), lockout.toString());
            assertTrue(lockout.path("lastFailure").isNull(), lockout.toString());
            assertTrue(lockout.path("lastIpFailure").isNull(), lockout.toString());
            assertTrue(lockout.path("lockedUntil").isNull(), lockout.toString());
        }));
    }

    @Test
    void anUnknownUserIsNotFound() {
        call("getUserLockout", args("userId", UUID.randomUUID().toString()), error("404"));
    }

    @Test
    void clearsOneUsersLockout() throws Exception {
        protect();
        lockOut("alice", alice);

        call("clearUserLockout", args("userId", alice, "expectedUsername", "alice"), okText("alice", realm));

        assertEquals(0, ((Number) status(alice).get("numFailures")).intValue());
        assertEquals(false, status(alice).get("disabled"));
    }

    @Test
    void clearingAnotherUsernameIsRefused() throws Exception {
        protect();
        lockOut("alice", alice);

        call("clearUserLockout", args("userId", alice, "expectedUsername", "bob"), error("is alice, not bob"));

        assertEquals(true, status(alice).get("disabled"));
    }

    @Test
    void clearingEveryLockoutNeedsConfirm() throws Exception {
        protect();
        giveBobAPassword();
        lockOut("alice", alice);
        lockOut("bob", bob);

        call("clearAllLockouts", args(), error("confirm=true"));
        assertEquals(true, status(alice).get("disabled"));

        call("clearAllLockouts", args("confirm", true), okText(realm));
        assertEquals(false, status(alice).get("disabled"));
        assertEquals(false, status(bob).get("disabled"));
    }

    @Test
    void lockoutWritesInMasterAreRefused() {
        call("clearUserLockout", Map.of("realm", "master", "userId", alice, "expectedUsername", "alice"),
                error("refused for the master realm"));
        call("clearAllLockouts", Map.of("realm", "master", "confirm", true), error("refused for the master realm"));
    }
}
