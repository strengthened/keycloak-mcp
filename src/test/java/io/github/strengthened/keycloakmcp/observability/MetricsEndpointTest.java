package io.github.strengthened.keycloakmcp.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Prometheus metrics on the management interface (port 9001 in test mode, 9000 otherwise), next to health and off
 * the main HTTP port.
 */
@QuarkusTest
public class MetricsEndpointTest {

    static final HttpClient HTTP = HttpClient.newHttpClient();

    @Test
    void metricsAreServedOnTheManagementPort() throws Exception {
        McpClients.connected().when().toolsList(page -> {
        }).thenAssertResults();

        HttpResponse<String> response = get("http://localhost:9001/q/metrics");

        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.body().contains("mcp_server_connections_active"), response.body());
        assertTrue(response.body().contains("mcp_server_requests_tools_list_seconds_count"), response.body());
    }

    @Test
    void metricsAreNotServedOnTheMainPort() throws Exception {
        assertEquals(404, get("http://localhost:8081/q/metrics").statusCode());
    }

    public static HttpResponse<String> get(String uri) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(uri)).build(), HttpResponse.BodyHandlers.ofString());
    }
}
