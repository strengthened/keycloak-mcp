package io.github.strengthened.keycloakmcp.transport;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

/** The {@code initialize} result carries the project icon, embedded so that clients without network access show it. */
@QuarkusTest
class ServerIconsTest {

    static final String INITIALIZE = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25",\
            "capabilities":{},"clientInfo":{"name":"icons-test","version":"1"}}}""";

    @TestHTTPResource("/mcp")
    URI mcp;

    @Test
    void initializeSendsTheProjectIconAsSvgAndPng() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(mcp)
                .POST(HttpRequest.BodyPublishers.ofString(INITIALIZE))
                .header("Authorization", "Bearer " + McpClients.accessToken(McpClients.ADMIN_USER))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), response.body());
        String body = response.body();
        JsonNode icons = new ObjectMapper().readTree(body.substring(body.indexOf('{')))
                .path("result").path("serverInfo").path("icons");

        assertEquals(2, icons.size(), icons.toString());
        assertIcon(icons.get(0), "image/svg+xml", "any", "docs/assets/icon.svg");
        assertIcon(icons.get(1), "image/png", "64x64", "docs/assets/icon-64.png");
    }

    static void assertIcon(JsonNode icon, String mimeType, String size, String file) throws Exception {
        assertEquals(mimeType, icon.path("mimeType").asText(), icon.toString());
        assertEquals(size, icon.path("sizes").path(0).asText(), icon.toString());
        String prefix = "data:" + mimeType + ";base64,";
        String src = icon.path("src").asText();
        assertEquals(prefix, src.substring(0, Math.min(prefix.length(), src.length())), "src of " + file);
        assertArrayEquals(Files.readAllBytes(Path.of(file)), Base64.getDecoder().decode(src.substring(prefix.length())),
                "src does not match " + file);
    }
}
