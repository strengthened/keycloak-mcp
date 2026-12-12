package io.github.strengthened.keycloakmcp.transport;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

import com.fasterxml.jackson.databind.JsonNode;

import io.github.strengthened.keycloakmcp.TestCa;

/**
 * Runs the packaged jar, or the native binary under {@code -Dnative}, against a Keycloak that serves HTTPS only, with a
 * certificate from a test CA the JDK does not trust: {@code KEYCLOAK_CA_FILE} is the only way in. Runs in the
 * integration-test phase because it needs the packaged application.
 */
class CustomCaIT {

    static final String PASSWORD = "custom-ca";
    static final String STORE = "/opt/keycloak/conf/server.p12";

    static TestCa ca;
    static GenericContainer<?> keycloak;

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
    }

    @AfterAll
    static void stopKeycloak() {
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

    /** One {@code listRealms} call over stdio with the configured admin, as the user would set it up. */
    static JsonNode stdioListRealms(Map<String, String> env) throws Exception {
        Path stderr = Files.createTempFile(Path.of("target"), "custom-ca", ".err");
        ProcessBuilder builder = new ProcessBuilder(AppLauncher.command("-Dquarkus.profile=stdio"))
                .redirectError(stderr.toFile());
        Map<String, String> all = new HashMap<>(Map.of(
                "KEYCLOAK_URL", "https://localhost:" + keycloak.getMappedPort(8443),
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

    /** The Keycloak image Dev Services use, so both test Keycloaks move together. */
    static String keycloakImage() throws Exception {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(Path.of("src/main/resources/application.properties"))) {
            properties.load(in);
        }
        return properties.getProperty("quarkus.keycloak.devservices.image-name");
    }
}
