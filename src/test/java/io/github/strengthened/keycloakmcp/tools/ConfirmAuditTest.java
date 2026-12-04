package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.ConfirmElicitationTest.awaitElicitation;
import static io.github.strengthened.keycloakmcp.tools.ConfirmElicitationTest.callAnswering;
import static io.github.strengthened.keycloakmcp.tools.ConfirmElicitationTest.elicitingClient;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.representations.idm.UserRepresentation;

import io.github.strengthened.keycloakmcp.McpClients;
import io.github.strengthened.keycloakmcp.tools.ClientSecretToolsTest.LogCapture;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/** In elicit mode, a refused confirmation is audited as declined; a client that can't be asked is a tool error. */
@QuarkusTest
@TestProfile(ElicitProfile.class)
class ConfirmAuditTest {

    @Inject
    Keycloak keycloak;

    String createThrowawayUser() {
        UserRepresentation user = new UserRepresentation();
        user.setUsername("tmp-" + UUID.randomUUID());
        user.setEnabled(true);
        keycloak.realm("acme").users().create(user).close();
        return keycloak.realm("acme").users().searchByUsername(user.getUsername(), true).getFirst().getId();
    }

    @AfterEach
    void deleteThrowawayUsers() {
        keycloak.realm("acme").users().searchByUsername("tmp-", false)
                .forEach(user -> keycloak.realm("acme").users().delete(user.getId()).close());
    }

    static String onlyAuditLine(LogCapture capture) {
        List<String> lines = ToolAuditTest.auditLines(capture);
        assertEquals(1, lines.size(), lines.toString());
        return lines.getFirst();
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = { "decline,null", "cancel,null", "accept,false" })
    void refusedDialogsAreDeclined(String action, Boolean confirm) {
        String id = createThrowawayUser();
        String line;
        try (LogCapture capture = new LogCapture()) {
            callAnswering("deleteUser", Map.of("realm", "acme", "userId", id, "expectedUsername", username(id)), action,
                    confirm,
                    response -> assertTrue(response.isError()));
            line = onlyAuditLine(capture);
        }

        assertTrue(line.contains("tool=\"deleteUser\" realm=\"acme\""), line);
        assertTrue(line.contains("outcome=\"declined\""), line);
    }

    String username(String id) {
        return keycloak.realm("acme").users().get(id).toRepresentation().getUsername();
    }

    @Test
    void anUnansweredDialogIsDeclined() {
        String id = createThrowawayUser();
        String line;
        try (LogCapture capture = new LogCapture()) {
            McpStreamableTestClient client = elicitingClient();
            var pending = client.when()
                    .toolsCall("deleteUser", Map.of("realm", "acme", "userId", id, "expectedUsername", username(id)),
                            response -> assertTrue(response.isError()));
            awaitElicitation(client);
            pending.thenAssertResults();
            client.disconnect();
            line = onlyAuditLine(capture);
        }

        assertTrue(line.contains("outcome=\"declined\""), line);
    }

    @Test
    void aClientWithoutElicitationIsAToolError() {
        String id = createThrowawayUser();
        String line;
        try (LogCapture capture = new LogCapture()) {
            McpClients.connected().when()
                    .toolsCall("deleteUser",
                            Map.of("realm", "acme", "userId", id, "expectedUsername", username(id), "confirm", true),
                            response -> assertTrue(response.isError()))
                    .thenAssertResults();
            line = onlyAuditLine(capture);
        }

        assertTrue(line.contains("outcome=\"tool_error\""), line);
    }

    @Test
    void anAcceptedDialogIsOk() {
        String id = createThrowawayUser();
        String line;
        try (LogCapture capture = new LogCapture()) {
            callAnswering("deleteUser", Map.of("realm", "acme", "userId", id, "expectedUsername", username(id)), "accept", true,
                    response -> assertTrue(!response.isError()));
            line = onlyAuditLine(capture);
        }

        assertTrue(line.contains("outcome=\"ok\""), line);
    }
}
