package io.github.strengthened.keycloakmcp.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkiverse.mcp.server.ToolCallException;

class SmtpChangesTest {

    static final String MASK = "**********";

    /** Stored settings as Keycloak returns them: basic auth with a password, shown masked. */
    static Map<String, String> basic() {
        return new HashMap<>(Map.of("host", "mail.example.test", "port", "587", "from", "kc@example.test",
                "starttls", "true", "auth", "true", "user", "mailer", "password", MASK));
    }

    static Map<String, String> given(String... pairs) {
        Map<String, String> given = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            given.put(pairs[i], pairs[i + 1]);
        }
        return given;
    }

    static String refusal(Map<String, String> stored, Map<String, String> given, String password) {
        return assertThrows(ToolCallException.class, () -> SmtpChanges.of(stored, given, password)).getMessage();
    }

    @Test
    void mergeKeepsTheFieldsNotGivenAndTheMaskedPassword() {
        SmtpChanges changes = SmtpChanges.of(basic(), given("fromDisplayName", "Keycloak"), null);

        Map<String, String> body = changes.body();
        assertEquals("Keycloak", body.get("fromDisplayName"));
        assertEquals("mail.example.test", body.get("host"));
        assertEquals("mailer", body.get("user"));
        assertEquals(MASK, body.get("password"), "the masked password keeps the stored one");
        assertEquals("Change SMTP settings of realm acme: fromDisplayName (none) → \"Keycloak\". Realm-level change.",
                changes.question("acme"));
    }

    @Test
    void valuesThatMatchTheStoredOnesChangeNothing() {
        assertTrue(SmtpChanges.of(basic(), given("host", "mail.example.test", "port", "587", "ssl", "false"), null)
                .isEmpty());
    }

    @Test
    void aDestinationChangeNeedsANewPasswordWhileAuthIsOn() {
        String message = refusal(basic(), given("host", "smtp.example.test", "port", "465"), null);

        assertTrue(message.contains("host, port"), message);
        assertTrue(message.contains("password"), message);
        assertTrue(message.contains("Nothing was changed."), message);
    }

    @Test
    void aDestinationChangeWithANewPasswordSendsItAndNeverShowsIt() {
        SmtpChanges changes = SmtpChanges.of(basic(), given("host", "smtp.example.test"), "n3w-pw");

        assertEquals("n3w-pw", changes.body().get("password"));
        assertEquals("Change SMTP settings of realm acme: host \"mail.example.test\" → \"smtp.example.test\";"
                + " password (set) → (new). Realm-level change.", changes.question("acme"));
    }

    @Test
    void turningAuthOnNeedsAUserAndAPassword() {
        Map<String, String> noAuth = new HashMap<>(Map.of("host", "mail.example.test", "from", "kc@example.test"));

        assertTrue(refusal(noAuth, given("auth", "true", "user", "mailer"), null).contains("password"));
        assertTrue(refusal(noAuth, given("auth", "true"), "pw").contains("user"));

        SmtpChanges changes = SmtpChanges.of(noAuth, given("auth", "true", "user", "mailer"), "pw");
        assertEquals("Change SMTP settings of realm acme: auth false → true; user (none) → \"mailer\";"
                + " password (none) → (new). Realm-level change.", changes.question("acme"));
    }

    @Test
    void turningAuthOffDropsTheUserAndThePassword() {
        SmtpChanges changes = SmtpChanges.of(basic(), given("auth", "false"), null);

        assertFalse(changes.body().containsKey("user"));
        assertFalse(changes.body().containsKey("password"));
        assertEquals("Change SMTP settings of realm acme: auth true → false; user \"mailer\" → (none);"
                + " password (set) → (none). Realm-level change.", changes.question("acme"));
    }

    @Test
    void aUserOrPasswordWithoutAuthIsRefused() {
        Map<String, String> noAuth = new HashMap<>(Map.of("host", "mail.example.test", "from", "kc@example.test"));

        assertTrue(refusal(noAuth, given("user", "mailer"), null).contains("auth"));
        assertTrue(refusal(noAuth, given(), "pw").contains("auth"));
    }

    @Test
    void tokenAuthStoredRefusesDestinationAndAuthChanges() {
        Map<String, String> token = new HashMap<>(Map.of("host", "mail.example.test", "port", "587", "from",
                "kc@example.test", "auth", "true", "authType", "token", "user", "mailer", "authTokenUrl",
                "https://idp.example.test/token", "authTokenClientId", "smtp", "authTokenClientSecret", MASK));

        assertTrue(refusal(token, given("host", "smtp.example.test"), null).contains("token"));
        assertTrue(refusal(token, given("auth", "false"), null).contains("token"));
        assertTrue(refusal(token, given(), "pw").contains("token"));

        SmtpChanges changes = SmtpChanges.of(token, given("fromDisplayName", "Keycloak"), null);
        assertEquals(MASK, changes.body().get("authTokenClientSecret"));
        assertEquals("https://idp.example.test/token", changes.body().get("authTokenUrl"));
    }

    @Test
    void anEmptyTextClearsAnOptionalField() {
        Map<String, String> stored = basic();
        stored.put("replyTo", "help@example.test");

        SmtpChanges changes = SmtpChanges.of(stored, given("replyTo", ""), null);

        assertFalse(changes.body().containsKey("replyTo"));
        assertTrue(changes.question("acme").contains("replyTo \"help@example.test\" → (none)"),
                changes.question("acme"));
    }

    @Test
    void aBlankHostOrSenderIsRefused() {
        assertTrue(refusal(basic(), given("host", " "), "pw").contains("host"));
        assertTrue(refusal(basic(), given("from", ""), "pw").contains("from"));
    }

    @Test
    void firstSettingsNeedAHostAndASender() {
        assertTrue(refusal(Map.of(), given("from", "kc@example.test"), null).contains("host"));
        assertNull(SmtpChanges.of(Map.of(), given("host", "h", "from", "kc@example.test"), null).body()
                .get("password"));
    }

    @Test
    void readBackCatchesADroppedPasswordAndAFieldThatDidNotStick() {
        SmtpChanges changes = SmtpChanges.of(basic(), given("fromDisplayName", "Keycloak"), null);

        Map<String, String> dropped = changes.body();
        dropped.remove("password");
        assertTrue(assertThrows(ToolCallException.class, () -> changes.requireApplied(dropped)).getMessage()
                .contains("password"));

        Map<String, String> stale = changes.body();
        stale.remove("fromDisplayName");
        assertEquals("Keycloak did not apply fromDisplayName (asked \"Keycloak\", still (none)).",
                assertThrows(ToolCallException.class, () -> changes.requireApplied(stale)).getMessage());

        changes.requireApplied(changes.body());
    }
}
