package io.github.strengthened.keycloakmcp.transport;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.quarkus.test.junit.QuarkusTest;

/**
 * Starts the packaged jar, or the native binary under {@code -Dnative}, with the http profile against Dev Services
 * Keycloak and checks the startup refusals: CORS origins, and client secret tools combined with logging that would
 * record the secrets. Runs in the integration-test phase because it needs the packaged application.
 */
@QuarkusTest
class HttpStartupIT {

    static final String STARTED = "started in";
    static final Duration TIMEOUT = Duration.ofSeconds(60);
    static final Pattern MANAGEMENT = Pattern.compile("Management interface listening on http://[^:]+:(\\d+)");
    static final Pattern MAIN = Pattern.compile("Listening on: http://[^:]+:(\\d+)");
    static final ObjectMapper JSON = new ObjectMapper();

    @ConfigProperty(name = "keycloak.url")
    String keycloakUrl;

    @Test
    void defaultStartHasTheFilterOnAndTrustsNoOrigin() throws Exception {
        String log = runUntilStarted(Map.of());

        assertFalse(log.contains("filter must be enabled"), log);
        // The extension's same startup check logs the empty allowlist at DEBUG, so the check did run
        assertTrue(log.contains("single-origin requests only"), log);
    }

    @Test
    void prodProfileStartsWithoutAdminCredentials() throws Exception {
        // prod is what the native image runs; like http it serves /mcp and acts as the signed-in user
        runUntilStarted(Map.of(), "-Dquarkus.profile=prod");
    }

    @Test
    void defaultStartSendsNoTelemetryAndLogsPlainText() throws Exception {
        try (ServerSocket collector = new ServerSocket(0)) {
            collector.setSoTimeout(3000);
            Path output = Files.createTempFile(Path.of("target"), "http-startup", ".log");
            // An endpoint and a short batch delay, so a running SDK would export within the wait below
            Process process = start(Map.of(
                    "QUARKUS_OTEL_EXPORTER_OTLP_ENDPOINT", "http://localhost:" + collector.getLocalPort(),
                    "QUARKUS_OTEL_BSP_SCHEDULE_DELAY", "100ms"), output);
            try {
                awaitStarted(process, output);
                String log = Files.readString(output);
                Matcher listening = MAIN.matcher(log);
                assertTrue(listening.find(), log);
                // An unauthenticated request still opens an HTTP server span when tracing runs
                HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + listening.group(1) + "/mcp"))
                        .POST(HttpRequest.BodyPublishers.ofString("{}")).build(),
                        HttpResponse.BodyHandlers.ofString());

                assertThrows(SocketTimeoutException.class, () -> collector.accept().close(),
                        "the server connected to the OTLP endpoint");
                assertFalse(Files.readString(output).lines().anyMatch(line -> line.startsWith("{")),
                        Files.readString(output));
            } finally {
                stop(process);
            }
        }
    }

    @Test
    void jsonLogFormatWritesOnlyJsonLines() throws Exception {
        Path file = Files.createTempFile(Path.of("target"), "http-startup-file", ".log");
        String log = runUntilStarted(Map.of("MCP_LOG_FORMAT", "json",
                "QUARKUS_LOG_FILE_ENABLED", "true", "QUARKUS_LOG_FILE_PATH", file.toString()));

        assertTrue(log.contains("\"message\""), log);
        for (String line : log.lines().filter(l -> !l.isBlank()).toList()) {
            assertDoesNotThrow(() -> JSON.readTree(line), line);
        }
        String fileLog = Files.readString(file);
        assertTrue(fileLog.contains(STARTED), fileLog);
        for (String line : fileLog.lines().filter(l -> !l.isBlank()).toList()) {
            assertDoesNotThrow(() -> JSON.readTree(line), line);
        }
    }

    @Test
    void logFileFollowsTheDefaultTextFormat() throws Exception {
        Path file = Files.createTempFile(Path.of("target"), "http-startup-file", ".log");
        runUntilStarted(Map.of("QUARKUS_LOG_FILE_ENABLED", "true", "QUARKUS_LOG_FILE_PATH", file.toString()));

        String fileLog = Files.readString(file);
        assertTrue(fileLog.contains(STARTED), fileLog);
        assertFalse(fileLog.lines().anyMatch(line -> line.startsWith("{")), fileLog);
    }

    @Test
    void unknownLogFormatStopsStartup() throws Exception {
        String log = runUntilExited(Map.of("MCP_LOG_FORMAT", "yaml"));

        assertTrue(log.contains("MCP_LOG_FORMAT"), log);
    }

    @Test
    void readinessIsDownWhileTheIssuerIsUnreachable() throws Exception {
        Path output = Files.createTempFile(Path.of("target"), "http-startup", ".log");
        // Nothing listens on port 1: the OIDC tenant cannot reach its provider
        Process process = start(Map.of("KEYCLOAK_URL", "http://localhost:1"), output, "-Dquarkus.profile=prod");
        try {
            awaitStarted(process, output);
            String log = Files.readString(output);
            Matcher listening = MANAGEMENT.matcher(log);
            assertTrue(listening.find(), log);
            int management = Integer.parseInt(listening.group(1));
            HttpClient http = HttpClient.newHttpClient();
            HttpResponse<String> ready = http.send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + management + "/q/health/ready")).build(),
                    HttpResponse.BodyHandlers.ofString());
            HttpResponse<String> live = http.send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + management + "/q/health/live")).build(),
                    HttpResponse.BodyHandlers.ofString());

            assertEquals(503, ready.statusCode(), ready.body());
            assertTrue(ready.body().contains("OIDC Provider Health Check"), ready.body());
            assertEquals(200, live.statusCode(), live.body());
        } finally {
            stop(process);
        }
    }

    @Test
    void bareWildcardStopsStartup() throws Exception {
        Path output = Files.createTempFile(Path.of("target"), "http-startup", ".log");
        Process process = start(Map.of("MCP_CORS_ORIGINS", "*"), output);
        boolean exited = process.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        String log = Files.readString(output);
        if (!exited) {
            stop(process);
        }

        assertTrue(exited, "expected the server to exit:\n" + log);
        assertNotEquals(0, process.exitValue(), log);
        assertTrue(log.contains("MCP_CORS_ORIGINS contains '*'"), log);
        assertFalse(log.contains(STARTED), log);
    }

    @Test
    void regexOriginStartsWithAWarning() throws Exception {
        // List values treat a backslash as an escape, so the variable doubles each one
        String log = runUntilStarted(Map.of("MCP_CORS_ORIGINS", "/https://[a-z]+\\\\.corp\\\\.example/"));

        assertTrue(log.contains("matching the regular expression /https://[a-z]+\\.corp\\.example/"), log);
    }

    @Test
    void clientSecretsWithTrafficLoggingStopStartup() throws Exception {
        String log = runUntilExited(Map.of("MCP_CLIENT_SECRETS_ENABLED", "true",
                "QUARKUS_MCP_SERVER_TRAFFIC_LOGGING_ENABLED", "true"));

        assertTrue(log.contains("quarkus.mcp.server.traffic-logging.enabled"), log);
    }

    @Test
    void clientSecretsWithRestClientBodyLoggingStopStartup() throws Exception {
        String log = runUntilExited(Map.of("MCP_CLIENT_SECRETS_ENABLED", "true",
                "QUARKUS_REST_CLIENT_LOGGING_SCOPE", "request-response"));

        assertTrue(log.contains("quarkus.rest-client.logging.scope"), log);
    }

    @Test
    void anUnreadableDocsDirStopsStartup() throws Exception {
        String log = runUntilExited(Map.of("MCP_DOCS_DIR", "/nonexistent/docs-dir"));

        assertTrue(log.contains("MCP_DOCS_DIR is /nonexistent/docs-dir"), log);
    }

    @Test
    void noNetworkWithoutADocsDirStopsStartup() throws Exception {
        String log = runUntilExited(Map.of("MCP_DOCS_NETWORK", "false"));

        assertTrue(log.contains("MCP_DOCS_NETWORK=false"), log);
    }

    @Test
    void clientSecretsAloneStart() throws Exception {
        runUntilStarted(Map.of("MCP_CLIENT_SECRETS_ENABLED", "true"));
    }

    @Test
    void bodyLoggingWithoutClientSecretsStarts() throws Exception {
        runUntilStarted(Map.of("QUARKUS_MCP_SERVER_TRAFFIC_LOGGING_ENABLED", "true",
                "QUARKUS_REST_CLIENT_LOGGING_SCOPE", "request-response"));
    }

    @Test
    void unknownDocsTlsConfigurationStopsStartup() throws Exception {
        String log = runUntilExited(Map.of("MCP_DOCS_TLS_CONFIGURATION", "no-such-tls"));

        assertTrue(log.contains("MCP_DOCS_TLS_CONFIGURATION names no-such-tls"), log);
    }

    @Test
    void missingKeycloakCaFileStopsStartup() throws Exception {
        String log = runUntilExited(Map.of("KEYCLOAK_CA_FILE", "target/no-such-keycloak-ca.pem"));

        assertTrue(log.contains("no-such-keycloak-ca.pem"), log);
    }

    /** Starts the jar, expects it to exit with an error before the started line, returns everything it logged. */
    String runUntilExited(Map<String, String> env) throws Exception {
        Path output = Files.createTempFile(Path.of("target"), "http-startup", ".log");
        Process process = start(env, output);
        boolean exited = process.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        String log = Files.readString(output);
        if (!exited) {
            stop(process);
        }

        assertTrue(exited, "expected the server to exit:\n" + log);
        assertNotEquals(0, process.exitValue(), log);
        assertFalse(log.contains(STARTED), log);
        return log;
    }

    /** Starts the jar, waits for the started line, stops it and returns everything it logged. */
    String runUntilStarted(Map<String, String> env) throws Exception {
        return runUntilStarted(env, "-Dquarkus.profile=http");
    }

    String runUntilStarted(Map<String, String> env, String profile) throws Exception {
        Path output = Files.createTempFile(Path.of("target"), "http-startup", ".log");
        Process process = start(env, output, profile);
        try {
            awaitStarted(process, output);
            return Files.readString(output);
        } finally {
            stop(process);
        }
    }

    static void awaitStarted(Process process, Path output) throws Exception {
        Instant deadline = Instant.now().plus(TIMEOUT);
        while (!Files.readString(output).contains(STARTED)) {
            assertTrue(process.isAlive(), "server exited before starting:\n" + Files.readString(output));
            assertTrue(Instant.now().isBefore(deadline), "server did not start:\n" + Files.readString(output));
            Thread.sleep(200);
        }
    }

    Process start(Map<String, String> env, Path output) throws Exception {
        return start(env, output, "-Dquarkus.profile=http");
    }

    /** No admin credentials: over HTTP the server calls Keycloak only with exchanged user tokens. */
    Process start(Map<String, String> env, Path output, String profile) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(AppLauncher.command(profile,
                "-Dquarkus.log.category.\"io.quarkiverse.mcp.server.http\".level=DEBUG"))
                .redirectErrorStream(true)
                .redirectOutput(output.toFile());
        Map<String, String> all = new HashMap<>(Map.of(
                "KEYCLOAK_URL", keycloakUrl,
                "MCP_OIDC_CLIENT_SECRET", "keycloak-mcp-server-secret",
                "QUARKUS_HTTP_PORT", "0",
                // A port the server picks itself keeps it off port 9000 on the build host, with no race for the port
                "QUARKUS_MANAGEMENT_PORT", "0"));
        all.putAll(env);
        builder.environment().putAll(all);
        return builder.start();
    }

    static void stop(Process process) throws InterruptedException {
        process.destroy();
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            process.destroyForcibly();
        }
    }
}
