package io.github.strengthened.keycloakmcp.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Writer;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.stream.Collectors;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.github.strengthened.keycloakmcp.TestCa;

/**
 * Runs the packaged jar, or the native binary under {@code -Dnative}, against a Keycloak that serves HTTPS only, with a
 * certificate from a test CA the JDK does not trust: {@code KEYCLOAK_CA_FILE} is the only way in. Runs in the
 * integration-test phase because it needs the packaged application.
 */
class CustomCaIT {

    static final String PASSWORD = "custom-ca";
    static final String STORE = "/opt/keycloak/conf/server.p12";

    static final ObjectMapper JSON = new ObjectMapper();

    static TestCa ca;
    static GenericContainer<?> keycloak;
    static HttpClient https;
    static final HttpClient HTTP = HttpClient.newHttpClient();

    @BeforeAll
    static void startKeycloak() throws Exception {
        ca = TestCa.in(Path.of("target", "custom-ca"), "CustomCa-Test-CA", PASSWORD);
        keycloak = new GenericContainer<>(keycloakImage())
                .withCopyFileToContainer(MountableFile.forHostPath(ca.serverStore(), 0644), STORE)
                .withCopyFileToContainer(MountableFile.forHostPath("docker/realms/acme.json", 0644),
                        "/opt/keycloak/data/import/acme.json")
                .withEnv(Map.of(
                        "KC_BOOTSTRAP_ADMIN_USERNAME", "admin",
                        "KC_BOOTSTRAP_ADMIN_PASSWORD", "admin",
                        "KC_HTTPS_KEY_STORE_FILE", STORE,
                        "KC_HTTPS_KEY_STORE_PASSWORD", PASSWORD))
                .withCommand("start-dev", "--import-realm")
                // start-dev keeps HTTP on 8080 too; only 8443 is exposed, so the server reaches Keycloak over HTTPS only
                .withExposedPorts(8443)
                .waitingFor(Wait.forLogMessage(".*started in.*https://.*", 1));
        keycloak.start();
        https = HttpClient.newBuilder().sslContext(trusting(ca.caPem())).build();
        seedMaster();
    }

    @AfterAll
    static void stopKeycloak() {
        HTTP.close();
        if (https != null) {
            https.close();
        }
        if (keycloak != null) {
            keycloak.stop();
        }
    }

    @Test
    void stdioReachesKeycloakThroughTheCaFile() throws Exception {
        JsonNode call = stdioListRealms(Map.of("KEYCLOAK_CA_FILE", ca.caPem().toAbsolutePath().toString()));

        assertFalse(call.path("result").path("isError").asBoolean(), call.toString());
        assertTrue(call.toString().contains("acme"), call.toString());
    }

    @Test
    void stdioWithoutTheCaFileFailsTheCall() throws Exception {
        JsonNode call = stdioListRealms(Map.of());

        assertTrue(call.path("result").path("isError").asBoolean(), call.toString());
        assertTrue(call.toString().contains("Failed to create SSL connection"), call.toString());
    }

    @Test
    void httpReachesKeycloakThroughTheCaFile() throws Exception {
        Path output = Files.createTempFile(Path.of("target"), "custom-ca-http", ".log");
        ProcessBuilder builder = new ProcessBuilder(AppLauncher.command("-Dquarkus.profile=http"))
                .redirectErrorStream(true)
                .redirectOutput(output.toFile());
        builder.environment().putAll(Map.of(
                "KEYCLOAK_URL", keycloakUrl(),
                "KEYCLOAK_CA_FILE", ca.caPem().toAbsolutePath().toString(),
                "MCP_OIDC_CLIENT_SECRET", "keycloak-mcp-server-secret",
                "MCP_DOCS_ENABLED", "false",
                "QUARKUS_HTTP_PORT", "0",
                "QUARKUS_MANAGEMENT_PORT", "0"));
        Process process = builder.start();
        try {
            HttpStartupIT.awaitStarted(process, output);
            Matcher listening = HttpStartupIT.MAIN.matcher(Files.readString(output));
            assertTrue(listening.find(), Files.readString(output));
            URI mcp = URI.create("http://localhost:" + listening.group(1) + "/mcp");
            // Issuer discovery and JWKS check the token, the exchange trades it, the caller client uses the result
            String token = token("keycloak-mcp", "mcp-user", "mcp-user", "mcp:tools");

            HttpResponse<String> init = mcp(mcp, token, null, """
                    {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25",\
                    "capabilities":{},"clientInfo":{"name":"custom-ca","version":"1"}}}""");
            assertEquals(200, init.statusCode(), init.body());
            String session = init.headers().firstValue("Mcp-Session-Id").orElseThrow();
            mcp(mcp, token, session, """
                    {"jsonrpc":"2.0","method":"notifications/initialized"}""");
            HttpResponse<String> call = mcp(mcp, token, session, """
                    {"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"listRealms","arguments":{}}}""");

            assertEquals(200, call.statusCode(), call.body());
            assertFalse(call.body().contains("\"isError\":true"), call.body() + "\n" + Files.readString(output));
            assertTrue(call.body().contains("acme"), call.body());
        } finally {
            HttpStartupIT.stop(process);
        }
    }

    /** One {@code listRealms} call over stdio with the configured admin, as the user would set it up. */
    static JsonNode stdioListRealms(Map<String, String> env) throws Exception {
        Path stderr = Files.createTempFile(Path.of("target"), "custom-ca", ".err");
        ProcessBuilder builder = new ProcessBuilder(AppLauncher.command("-Dquarkus.profile=stdio"))
                .redirectError(stderr.toFile());
        Map<String, String> all = new HashMap<>(Map.of(
                "KEYCLOAK_URL", keycloakUrl(),
                "KEYCLOAK_USERNAME", "admin",
                "KEYCLOAK_PASSWORD", "admin",
                "MCP_DOCS_ENABLED", "false"));
        all.putAll(env);
        builder.environment().putAll(all);
        Process process = builder.start();
        try (Writer stdin = process.outputWriter(StandardCharsets.UTF_8);
                BufferedReader out = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            StdioSmokeIT.send(stdin, """
                    {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25",\
                    "capabilities":{},"clientInfo":{"name":"custom-ca","version":"1"}}}""");
            StdioSmokeIT.readUntilId(out, 1, new ArrayList<>());
            StdioSmokeIT.send(stdin, """
                    {"jsonrpc":"2.0","method":"notifications/initialized"}""");
            StdioSmokeIT.send(stdin, """
                    {"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"listRealms","arguments":{}}}""");
            return StdioSmokeIT.readUntilId(out, 2, new ArrayList<>());
        } finally {
            process.destroy();
            process.waitFor(10, TimeUnit.SECONDS);
        }
    }

    static String keycloakUrl() {
        return "https://localhost:" + keycloak.getMappedPort(8443);
    }

    /** One JSON-RPC message to {@code /mcp}; an SSE answer comes back as its {@code data:} lines. */
    static HttpResponse<String> mcp(URI mcp, String token, String session, String message) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(mcp)
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(message));
        if (session != null) {
            request.header("Mcp-Session-Id", session).header("MCP-Protocol-Version", "2025-11-25");
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** An access token from {@code master} by password grant. */
    static String token(String clientId, String username, String password, String scope) throws Exception {
        Map<String, String> form = new HashMap<>(Map.of("grant_type", "password", "client_id", clientId,
                "username", username, "password", password));
        if (scope != null) {
            form.put("scope", scope);
        }
        String body = form.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        HttpResponse<String> response = https.send(HttpRequest.newBuilder(
                URI.create(keycloakUrl() + "/realms/master/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), response.body());
        return JSON.readTree(response.body()).path("access_token").asText();
    }

    /** The objects of {@code docker/master.json} in {@code master}, as {@code MasterFixture} adds them for Dev Services. */
    static void seedMaster() throws Exception {
        String admin = token("admin-cli", "admin", "admin", null);
        JsonNode fixture = JSON.readTree(Path.of("docker/master.json").toFile());
        for (JsonNode scope : fixture.path("clientScopes")) {
            adminPost(admin, "/client-scopes", scope, 201);
        }
        ObjectNode rest = JSON.createObjectNode().put("ifResourceExists", "SKIP");
        rest.set("roles", fixture.get("roles"));
        rest.set("clients", fixture.get("clients"));
        rest.set("users", fixture.get("users"));
        adminPost(admin, "/partialImport", rest, 200);
    }

    static void adminPost(String token, String path, JsonNode body, int expected) throws Exception {
        HttpResponse<String> response = https.send(HttpRequest.newBuilder(
                URI.create(keycloakUrl() + "/admin/realms/master" + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(expected, response.statusCode(), path + ": " + response.body());
    }

    /** A TLS context that trusts only the CA in {@code pem}. */
    static SSLContext trusting(Path pem) throws Exception {
        KeyStore trust = KeyStore.getInstance(KeyStore.getDefaultType());
        trust.load(null, null);
        try (InputStream in = Files.newInputStream(pem)) {
            trust.setCertificateEntry("ca", CertificateFactory.getInstance("X.509").generateCertificate(in));
        }
        TrustManagerFactory managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        managers.init(trust);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, managers.getTrustManagers(), null);
        return context;
    }

    /** The Keycloak image Dev Services use, so both test Keycloaks move together. */
    static String keycloakImage() throws Exception {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(Path.of("src/main/resources/application.properties"))) {
            properties.load(in);
        }
        return properties.getProperty("quarkus.keycloak.devservices.image-name");
    }
}
