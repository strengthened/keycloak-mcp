package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.readTree;
import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import jakarta.inject.Inject;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.IdentityProviderRepresentation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.FakeKeys;
import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/** Keycloak fetches from itself here: inside its container it listens on port 8080, so no test leaves the machine. */
@QuarkusTest
class IdentityProviderConfigToolsTest {

    static final String ACME = "http://localhost:8080/realms/acme";
    static final String DISCOVERY = ACME + "/.well-known/openid-configuration";
    static final String SAML_METADATA = ACME + "/protocol/saml/descriptor";

    @Inject
    Keycloak keycloak;

    RealmResource acme() {
        return keycloak.realm("acme");
    }

    static String throwawayAlias() {
        return "tmp-idp-config-" + UUID.randomUUID();
    }

    @AfterEach
    void deleteThrowaways() {
        acme().identityProviders().findAll().stream()
                .filter(provider -> provider.getAlias().startsWith("tmp-idp-config-"))
                .forEach(provider -> acme().identityProviders().get(provider.getAlias()).remove());
    }

    static Map<String, Object> importArgs(String providerId, String url) {
        return Map.of("realm", "acme", "providerId", providerId, "url", url, "confirm", true);
    }

    static Map<String, String> config(String json) throws Exception {
        return new ObjectMapper().readerForMapOf(String.class).readValue(json);
    }

    /** Calls the tool and expects a failure whose message starts with {@code message}. */
    static void fails(String tool, Map<String, Object> arguments, String message) {
        McpStreamableTestClient client = McpClients.connected();
        client.when()
                .toolsCall(tool, arguments, response -> {
                    assertTrue(response.isError(), text(response));
                    assertTrue(text(response).startsWith(message), text(response));
                })
                .thenAssertResults();
        client.disconnect();
    }

    @Test
    void importOfADiscoveryDocumentGivesAConfigThatCreatesAProvider() {
        String alias = throwawayAlias();
        Map<String, String> imported = new HashMap<>();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("importIdentityProviderConfig", importArgs("oidc", DISCOVERY), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode config = readTree(text(response));
                    assertEquals(ACME, config.get("issuer").asText());
                    assertEquals(ACME + "/protocol/openid-connect/auth", config.get("authorizationUrl").asText());
                    assertEquals(ACME + "/protocol/openid-connect/token", config.get("tokenUrl").asText());
                    assertEquals(ACME + "/protocol/openid-connect/certs", config.get("jwksUrl").asText());
                    config.fields().forEachRemaining(e -> imported.put(e.getKey(), e.getValue().asText()));
                })
                .thenAssertResults();
        imported.put("clientId", "acme-broker");
        imported.put("clientSecret", "s3cret-value");
        client.when()
                .toolsCall("createIdentityProvider",
                        Map.of("realm", "acme", "alias", alias, "providerId", "oidc", "config", imported),
                        response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();

        client.disconnect();
        assertEquals(ACME, acme().identityProviders().get(alias).toRepresentation().getConfig().get("issuer"));
    }

    @Test
    void importOfSamlMetadataGivesTheSignOnUrlAndCertificate() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("importIdentityProviderConfig", importArgs("saml", SAML_METADATA), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode config = readTree(text(response));
                    assertEquals(ACME + "/protocol/saml", config.get("singleSignOnServiceUrl").asText());
                    assertFalse(config.get("signingCertificate").asText().isBlank());
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void importRefusesATypeWithNoMetadataDocument() {
        fails("importIdentityProviderConfig", importArgs("google", DISCOVERY),
                "Keycloak imports a config only for oidc, keycloak-oidc, oauth2, saml, not for google.");
    }

    @Test
    void importRefusesAUrlThatIsNotPlainHttpOrHttps() {
        String message = "The URL must be an absolute http or https URL with a host and without user info.";
        fails("importIdentityProviderConfig", importArgs("oidc", "file:///etc/passwd"), message);
        fails("importIdentityProviderConfig", importArgs("oidc", "http://admin:pw@localhost:8080/x"), message);
        fails("importIdentityProviderConfig", importArgs("oidc", "not a url"), message);
        fails("importIdentityProviderConfig", importArgs("oidc", "/realms/acme"), message);
    }

    @Test
    void importRefusesADocumentThatIsNotMetadataOfThatType() {
        fails("importIdentityProviderConfig", importArgs("oidc", ACME), ACME
                + " is not an OpenID Connect discovery document: it gives no authorizationUrl and tokenUrl.");
    }

    @Test
    void importNamesTheUrlWhenKeycloakCannotReadIt() {
        String url = "http://localhost:1/metadata";
        fails("importIdentityProviderConfig", importArgs("oidc", url), "Keycloak could not import from " + url
                + ": it must answer with an OpenID Connect discovery document, without a redirect.");
        fails("importIdentityProviderConfig", importArgs("saml", DISCOVERY), "Keycloak could not import from "
                + DISCOVERY + ": it must answer with SAML metadata, without a redirect.");
    }

    @Test
    void importIsRefusedForMasterAndWithoutConfirm() {
        fails("importIdentityProviderConfig",
                Map.of("realm", "master", "providerId", "oidc", "url", DISCOVERY, "confirm", true),
                "importIdentityProviderConfig is refused for the master realm");
        fails("importIdentityProviderConfig", Map.of("realm", "acme", "providerId", "oidc", "url", DISCOVERY),
                "importIdentityProviderConfig is destructive and runs only with confirm=true.");
    }

    static Map<String, String> oidcConfig(String jwksUrl) {
        return Map.of("clientId", "acme-broker", "clientSecret", "s3cret-value", "authorizationUrl",
                "https://idp.example/auth", "tokenUrl", "https://idp.example/token", "useJwksUrl", "true", "jwksUrl",
                jwksUrl);
    }

    static final Map<String, String> SAML_CONFIG = Map.of("singleSignOnServiceUrl", "https://idp.example/sso");

    String createProvider(String providerId, Map<String, String> config, boolean enabled) {
        IdentityProviderRepresentation provider = new IdentityProviderRepresentation();
        provider.setAlias(throwawayAlias());
        provider.setProviderId(providerId);
        provider.setEnabled(enabled);
        provider.setConfig(new HashMap<>(config));
        try (Response response = acme().identityProviders().create(provider)) {
            assertEquals(201, response.getStatus(), response.readEntity(String.class));
        }
        return provider.getAlias();
    }

    static void answers(String tool, Map<String, Object> arguments, Consumer<String> check) {
        McpStreamableTestClient client = McpClients.connected();
        client.when()
                .toolsCall(tool, arguments, response -> {
                    assertFalse(response.isError(), text(response));
                    check.accept(text(response));
                })
                .thenAssertResults();
        client.disconnect();
    }

    static Map<String, Object> provider(String alias) {
        return Map.of("realm", "acme", "alias", alias);
    }

    static Map<String, Object> confirmed(String alias) {
        return Map.of("realm", "acme", "alias", alias, "confirm", true);
    }

    @Test
    void exportOfASamlProviderReturnsItsServiceProviderDescriptor() {
        String alias = createProvider("saml", SAML_CONFIG, true);

        answers("exportIdentityProvider", provider(alias), xml -> {
            assertTrue(xml.contains("SPSSODescriptor"), xml);
            assertTrue(xml.contains("/broker/" + alias + "/endpoint"), xml);
        });
    }

    @Test
    void exportRefusesAProviderWithoutADescriptorAndAnUnknownAlias() {
        String alias = createProvider("oidc", oidcConfig(ACME + "/protocol/openid-connect/certs"), true);

        fails("exportIdentityProvider", provider(alias),
                "Only a saml provider has a descriptor to export; " + alias + " is of type oidc.");
        fails("exportIdentityProvider", provider("nope"), "Identity provider nope not found in realm acme");
    }

    @Test
    void reloadOfKeysSaysWhetherKeycloakReloadedThem() {
        String oidc = createProvider("oidc", oidcConfig(ACME + "/protocol/openid-connect/certs"), true);
        String saml = createProvider("saml", SAML_CONFIG, true);

        answers("reloadIdentityProviderKeys", confirmed(oidc),
                message -> assertEquals("Reloaded the keys of identity provider " + oidc + " in realm acme", message));
        answers("reloadIdentityProviderKeys", confirmed(saml), message -> assertEquals("No keys reloaded for identity"
                + " provider " + saml + " in realm acme: it needs useMetadataDescriptorUrl=true and"
                + " metadataDescriptorUrl in its config.", message));
    }

    @Test
    void reloadOfKeysNamesWhyItCannotReload() {
        String disabled = createProvider("oidc", oidcConfig(ACME + "/protocol/openid-connect/certs"), false);
        String unreachable = createProvider("oidc", oidcConfig("http://localhost:1/certs"), true);

        fails("reloadIdentityProviderKeys", confirmed(disabled), "Identity provider " + disabled
                + " is disabled, so Keycloak cannot reload its keys.");
        fails("reloadIdentityProviderKeys", confirmed(unreachable), "Keycloak could not reload the keys of identity"
                + " provider " + unreachable + ": its keys URL could not be read.");
        fails("reloadIdentityProviderKeys", confirmed("nope"), "Identity provider nope not found in realm acme");
        fails("reloadIdentityProviderKeys", Map.of("realm", "master", "alias", "any", "confirm", true),
                "reloadIdentityProviderKeys is refused for the master realm");
    }

    @Test
    void reloadOfKeysWithoutConfirmFetchesNothing() throws Exception {
        try (FakeKeys keys = new FakeKeys()) {
            String alias = createProvider("oidc", oidcConfig(keys.url()), true);

            fails("reloadIdentityProviderKeys", provider(alias),
                    "reloadIdentityProviderKeys is destructive and runs only with confirm=true.");
            assertEquals(0, keys.requests());

            answers("reloadIdentityProviderKeys", confirmed(alias), message -> assertEquals(
                    "Reloaded the keys of identity provider " + alias + " in realm acme", message));
            assertTrue(keys.requests() > 0);
        }
    }

    @Test
    void reloadOfKeysRefusesAStoredUrlTheImportWouldRefuse() {
        String alias = createProvider("oidc", oidcConfig("http://admin:pw@localhost:8080/certs"), true);

        fails("reloadIdentityProviderKeys", confirmed(alias),
                "The URL must be an absolute http or https URL with a host and without user info.");
    }

    static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n" + Base64.getMimeEncoder().encodeToString(der) + "\n-----END " + type
                + "-----\n";
    }

    static KeyPair keyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    /** The realm's RSA signing certificate, as base64 without PEM headers. */
    String realmCertificate() {
        return acme().keys().getKeyMetadata().getKeys().stream()
                .filter(key -> "RS256".equals(key.getAlgorithm()) && key.getCertificate() != null)
                .findFirst().orElseThrow().getCertificate();
    }

    static Map<String, Object> certificateArgs(String format, String content) {
        return Map.of("realm", "acme", "format", format, "content", content);
    }

    @Test
    void parsingACertificateGivesItAndItsPublicKey() {
        String certificate = realmCertificate();
        String pem = pem("CERTIFICATE", Base64.getDecoder().decode(certificate));

        answers("parseIdentityProviderCertificate", certificateArgs("CERTIFICATE_PEM", pem), json -> {
            assertEquals(certificate, readTree(json).get("certificate").asText());
            assertFalse(readTree(json).get("publicKey").asText().isBlank(), json);
        });
    }

    @Test
    void parsingAPublicKeyAndAJwksGivesThePublicKey() throws Exception {
        RSAPublicKey key = (RSAPublicKey) keyPair().getPublic();
        String base64 = Base64.getEncoder().encodeToString(key.getEncoded());
        Base64.Encoder url = Base64.getUrlEncoder().withoutPadding();
        String jwks = "{\"keys\":[{\"kty\":\"RSA\",\"use\":\"sig\",\"alg\":\"RS256\",\"kid\":\"partner-1\",\"n\":\""
                + url.encodeToString(key.getModulus().toByteArray()) + "\",\"e\":\""
                + url.encodeToString(key.getPublicExponent().toByteArray()) + "\"}]}";

        answers("parseIdentityProviderCertificate",
                certificateArgs("PUBLIC_KEY_PEM", pem("PUBLIC KEY", key.getEncoded())), json -> assertEquals(base64,
                        readTree(json).get("publicKey").asText().replaceAll("-----[A-Z ]+-----|\\s", ""), json));
        answers("parseIdentityProviderCertificate", certificateArgs("JWKS", jwks), json -> {
            assertEquals("partner-1", readTree(json).get("kid").asText(), json);
            assertEquals(base64, readTree(json).get("publicKey").asText(), json);
        });
    }

    static final String PRIVATE = "The content holds a private key, which is never sent to Keycloak. Give the"
            + " certificate or the public key only.";
    static final String NOT_A_CERTIFICATE = "The content is not one X.509 certificate in PEM form. Nothing was sent to Keycloak.";
    static final String NOT_A_PUBLIC_KEY = "The content is not one public key in PEM form. Nothing was sent to Keycloak.";
    static final String NOT_A_JWKS = "The content is not a JSON Web Key Set. Nothing was sent to Keycloak.";

    static void parsingFails(String format, String content, String message) {
        fails("parseIdentityProviderCertificate", certificateArgs(format, content), message);
    }

    @Test
    void parsingRefusesAPrivateKeyInAnyForm() throws Exception {
        byte[] der = keyPair().getPrivate().getEncoded();
        String bare = Base64.getEncoder().encodeToString(der);

        parsingFails("CERTIFICATE_PEM", pem("PRIVATE KEY", der), PRIVATE);
        parsingFails("CERTIFICATE_PEM", pem("CERTIFICATE", der), NOT_A_CERTIFICATE);
        parsingFails("PUBLIC_KEY_PEM", bare, NOT_A_PUBLIC_KEY);
        parsingFails("PUBLIC_KEY_PEM", pem("PUBLIC KEY", der), NOT_A_PUBLIC_KEY);
        parsingFails("JWKS", "{\"keys\":[{\"kty\":\"RSA\",\"n\":\"AQAB\",\"e\":\"AQAB\",\"d\":\"AQAB\"}]}", PRIVATE);
        parsingFails("JWKS", "{\"keys\":[{\"kty\":\"oct\",\"k\":\"c2VjcmV0\"}]}", PRIVATE);
    }

    @Test
    void parsingRefusesContentThatIsNotWhollyTheDeclaredFormat() {
        String secret = "{\"kty\":\"RSA\",\"d\":\"AQAB\"}";

        parsingFails("JWKS", "{\"keys\":[]} " + secret, NOT_A_JWKS);
        parsingFails("JWKS", "{\"keys\":[{\"kty\":\"RSA\",\"d\":\"AQAB\",}]}", NOT_A_JWKS);
        parsingFails("JWKS", secret, NOT_A_JWKS);
        parsingFails("CERTIFICATE_PEM", secret, NOT_A_CERTIFICATE);
        parsingFails("CERTIFICATE_PEM", pem("CERTIFICATE", Base64.getDecoder().decode(realmCertificate())) + secret,
                NOT_A_CERTIFICATE);
        parsingFails("PUBLIC_KEY_PEM", "not a key", NOT_A_PUBLIC_KEY);
    }

    @Test
    void parsingNamesTheFormatKeycloakCouldNotRead() throws Exception {
        RSAPublicKey key = (RSAPublicKey) keyPair().getPublic();
        Base64.Encoder url = Base64.getUrlEncoder().withoutPadding();
        // Keycloak takes the set's signing key, and this set has only an encryption key
        String jwks = "{\"keys\":[{\"kty\":\"RSA\",\"use\":\"enc\",\"kid\":\"enc-1\",\"n\":\""
                + url.encodeToString(key.getModulus().toByteArray()) + "\",\"e\":\""
                + url.encodeToString(key.getPublicExponent().toByteArray()) + "\"}]}";

        parsingFails("JWKS", jwks, "Keycloak could not read the content as JWKS.");
    }

    @Test
    void reloadOfKeysRefusesATypeKeycloakDoesNotReload() {
        String alias = createProvider("oauth2", Map.of("clientId", "c", "clientSecret", "s", "authorizationUrl",
                "https://idp.example/auth", "tokenUrl", "https://idp.example/token", "userInfoUrl",
                "https://idp.example/userinfo"), true);

        fails("reloadIdentityProviderKeys", confirmed(alias), "Keycloak cannot reload keys for a oauth2 provider;");
    }
}
