package io.github.strengthened.keycloakmcp.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.quarkus.test.junit.QuarkusTest;

/**
 * Health endpoints for the kubelet: served on the management interface (port 9001 in test mode, 9000 otherwise) and not
 * on the main HTTP port, with the OIDC provider check in readiness.
 */
@QuarkusTest
class HealthTest {

    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final ObjectMapper JSON = new ObjectMapper();
    static final String MANAGEMENT = "http://localhost:9001";
    static final String MAIN = "http://localhost:8081";

    @ParameterizedTest
    @ValueSource(strings = { "/q/health/live", "/q/health/ready", "/q/health/started" })
    void healthIsUpOnTheManagementPort(String path) throws Exception {
        HttpResponse<String> response = get(MANAGEMENT + path);

        assertEquals(200, response.statusCode(), response.body());
        assertEquals("UP", JSON.readTree(response.body()).path("status").asText(), response.body());
    }

    @Test
    void readinessIncludesTheOidcProviderCheck() throws Exception {
        JsonNode ready = JSON.readTree(get(MANAGEMENT + "/q/health/ready").body());

        assertTrue(ready.toString().contains("OIDC Provider Health Check"), ready.toString());
    }

    @ParameterizedTest
    @ValueSource(strings = { "/q/health", "/q/health/live", "/q/health/ready" })
    void healthIsNotServedOnTheMainPort(String path) throws Exception {
        HttpResponse<String> response = get(MAIN + path);

        assertEquals(404, response.statusCode(), response.body());
    }

    static HttpResponse<String> get(String uri) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(uri)).build(), HttpResponse.BodyHandlers.ofString());
    }
}
