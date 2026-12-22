package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.readTree;
import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.FederatedIdentityRepresentation;
import org.keycloak.representations.idm.IdentityProviderRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import com.fasterxml.jackson.databind.JsonNode;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Identity provider links and consents in flag mode, in a throwaway realm with the provider corp, the users alice and
 * bob, the client asks, which needs consent, and the client app, which gets offline tokens.
 */
@QuarkusTest
class UserLinkToolsTest {

    static final String CALLBACK = "http://localhost:33418/callback";
    static final HttpClient HTTP = HttpClient.newHttpClient();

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
        createClient("app", false);
        createClient("asks", true);
    }

    void createClient(String clientId, boolean consentRequired) {
        ClientRepresentation client = new ClientRepresentation();
        client.setClientId(clientId);
        client.setPublicClient(true);
        client.setDirectAccessGrantsEnabled(true);
        client.setConsentRequired(consentRequired);
        client.setRedirectUris(List.of(CALLBACK));
        kc().clients().create(client).close();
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
        user.setEmail(username + "@example.org");
        user.setFirstName("Tmp");
        user.setLastName(username);
        CredentialRepresentation password = new CredentialRepresentation();
        password.setType(CredentialRepresentation.PASSWORD);
        password.setValue(username);
        password.setTemporary(false);
        user.setCredentials(List.of(password));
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

    @Test
    void linksAndConsentsAreRefusedForMaster() {
        McpStreamableTestClient client = McpClients.connected();
        Map<String, Object> target = Map.of("realm", "master", "userId", alice, "expectedUsername", "alice",
                "provider", "corp", "externalUserId", "e", "externalUsername", "n", "clientId", "app", "confirm",
                true);

        for (String tool : List.of("linkUserFederatedIdentity", "unlinkUserFederatedIdentity", "revokeUserConsent")) {
            client.when()
                    .toolsCall(tool, target, response -> {
                        assertTrue(response.isError());
                        assertTrue(text(response).startsWith(tool + " is refused for the master"), text(response));
                    })
                    .thenAssertResults();
        }

        client.disconnect();
    }

    @Test
    void listAndRevokeConsentsAfterConfirmation() throws Exception {
        String offline = offlineToken("bob");
        String consented = consent("bob");
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listUserConsents", Map.of("realm", realm, "userId", bob), response -> {
                    assertFalse(response.isError(), text(response));
                    Map<String, JsonNode> consents = new HashMap<>();
                    readTree(text(response)).forEach(c -> consents.put(c.get("clientId").asText(), c));
                    assertEquals(Set.of("app", "asks"), consents.keySet(), text(response));
                    assertTrue(consents.get("app").get("offlineAccess").asBoolean(), text(response));
                    assertEquals(0, consents.get("app").get("grantedClientScopes").size(), text(response));
                    assertFalse(consents.get("asks").get("offlineAccess").asBoolean(), text(response));
                    assertTrue(consents.get("asks").get("grantedClientScopes").toString().contains("profile"),
                            text(response));
                    assertTrue(consents.get("asks").get("createdDate").asText().startsWith("20"), text(response));
                })
                .toolsCall("revokeUserConsent", args(bob, "bob", "clientId", "app"), response -> {
                    assertTrue(response.isError());
                })
                .thenAssertResults();
        offline = refreshed("app", offline);

        client.when()
                .toolsCall("revokeUserConsent", args(bob, "bob", "clientId", "app", "confirm", true), response -> {
                    assertFalse(response.isError(), text(response));
                })
                .toolsCall("revokeUserConsent", args(bob, "bob", "clientId", "asks", "confirm", true), response -> {
                    assertFalse(response.isError(), text(response));
                })
                .thenAssertResults();
        // calls in one batch are not ordered
        client.when()
                .toolsCall("revokeUserConsent", args(bob, "bob", "clientId", "asks", "confirm", true), response -> {
                    assertTrue(response.isError());
                    assertEquals("User bob has no consent or offline token for client asks", text(response));
                })
                .thenAssertResults();
        assertTrue(token(Map.of("grant_type", "refresh_token", "client_id", "app", "refresh_token", offline))
                .has("error"));
        assertTrue(token(Map.of("grant_type", "refresh_token", "client_id", "asks", "refresh_token", consented))
                .has("error"));
        assertEquals(List.of(), kc().users().get(bob).getConsents());

        client.disconnect();
    }

    /** Refreshes, which proves the token works, and returns the new refresh token. */
    String refreshed(String clientId, String refreshToken) throws Exception {
        JsonNode tokens = token(
                Map.of("grant_type", "refresh_token", "client_id", clientId, "refresh_token", refreshToken));
        assertTrue(tokens.has("refresh_token"), tokens.toString());
        return tokens.get("refresh_token").asText();
    }

    String offlineToken(String username) throws Exception {
        JsonNode tokens = token(Map.of("grant_type", "password", "client_id", "app", "username", username, "password",
                username, "scope", "openid offline_access"));
        assertTrue(tokens.has("refresh_token"), tokens.toString());
        return tokens.get("refresh_token").asText();
    }

    String realmUrl() {
        return ConfigProvider.getConfig().getValue("keycloak.url", String.class) + "/realms/" + realm;
    }

    JsonNode token(Map<String, String> form) throws Exception {
        return readTree(HTTP.send(post(URI.create(realmUrl() + "/protocol/openid-connect/token"), form).build(),
                HttpResponse.BodyHandlers.ofString()).body());
    }

    /** Signs in to asks in the browser flow, grants the consent and returns the refresh token. */
    String consent(String username) throws Exception {
        HttpResponse<String> login = HTTP.send(HttpRequest.newBuilder(URI.create(realmUrl()
                + "/protocol/openid-connect/auth?response_type=code&client_id=asks&scope=openid&redirect_uri="
                + URLEncoder.encode(CALLBACK, StandardCharsets.UTF_8))).build(), HttpResponse.BodyHandlers.ofString());
        String cookies = cookies(login);
        URI credentials = URI.create(find(login.body(), "action=\"([^\"]+)\""));
        HttpResponse<String> toConsent = HTTP.send(
                post(credentials, Map.of("username", username, "password", username)).header("Cookie", cookies)
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        URI consentPage = URI.create(toConsent.headers().firstValue("Location").orElseThrow());
        HttpResponse<String> page = HTTP.send(HttpRequest.newBuilder(consentPage).header("Cookie", cookies).build(),
                HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> granted = HTTP.send(
                post(credentials.resolve(find(page.body(), "action=\"([^\"]+)\"")),
                        Map.of("session_code", find(page.body(), "name=\"session_code\" value=\"([^\"]+)\""),
                                "accept", "Yes"))
                        .header("Cookie", cookies).build(),
                HttpResponse.BodyHandlers.ofString());
        String location = granted.headers().firstValue("Location").orElseThrow();
        JsonNode tokens = token(Map.of("grant_type", "authorization_code", "client_id", "asks", "code",
                find(location, "code=([^&]+)"), "redirect_uri", CALLBACK));
        assertTrue(tokens.has("refresh_token"), tokens.toString());
        return tokens.get("refresh_token").asText();
    }

    private static String find(String text, String pattern) {
        Matcher matcher = Pattern.compile(pattern).matcher(text);
        assertTrue(matcher.find(), pattern + " not in " + text);
        return matcher.group(1).replace("&amp;", "&");
    }

    /** Keycloak marks its cookies Secure, which java.net.CookieManager never sends over http. */
    private static String cookies(HttpResponse<?> response) {
        return response.headers().allValues("Set-Cookie").stream()
                .map(cookie -> cookie.split(";", 2)[0])
                .collect(Collectors.joining("; "));
    }

    private static HttpRequest.Builder post(URI uri, Map<String, String> form) {
        String body = form.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return HttpRequest.newBuilder(uri).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body));
    }

}
