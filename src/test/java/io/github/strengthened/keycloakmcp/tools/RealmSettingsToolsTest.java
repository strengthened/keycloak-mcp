package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.AdminEventRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.info.ThemeInfoRepresentation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/** The realm settings tools in flag mode, each test in its own throwaway realm. */
@QuarkusTest
class RealmSettingsToolsTest {

    static final ObjectMapper JSON = new ObjectMapper();

    @Inject
    Keycloak keycloak;

    String realm;

    @BeforeEach
    void createRealm() {
        RealmRepresentation created = new RealmRepresentation();
        created.setRealm("tmp-rs-" + UUID.randomUUID());
        created.setEnabled(true);
        created.setDisplayName("Before");
        created.setAdminEventsEnabled(true);
        keycloak.realms().create(created);
        realm = created.getRealm();
    }

    @AfterEach
    void deleteRealms() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith("tmp-rs-"))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
    }

    RealmResource kc() {
        return keycloak.realm(realm);
    }

    RealmRepresentation current() {
        return kc().toRepresentation();
    }

    /** Admin events that changed the realm itself. */
    List<AdminEventRepresentation> realmUpdates() {
        return kc().getAdminEvents().stream()
                .filter(e -> "REALM".equals(e.getResourceType()) && "UPDATE".equals(e.getOperationType())).toList();
    }

    Map<String, Object> args(Object... pairs) {
        Map<String, Object> args = new HashMap<>(Map.of("realm", realm));
        for (int i = 0; i < pairs.length; i += 2) {
            args.put((String) pairs[i], pairs[i + 1]);
        }
        return args;
    }

    static void call(String tool, Map<String, Object> args, Consumer<ToolResponse> check) {
        McpStreamableTestClient client = McpClients.connected();
        client.when().toolsCall(tool, args, check).thenAssertResults();
        client.disconnect();
    }

    static JsonNode json(ToolResponse response) {
        try {
            return JSON.readTree(text(response));
        } catch (Exception e) {
            throw new AssertionError(text(response), e);
        }
    }

    static Consumer<ToolResponse> ok(Consumer<JsonNode> check) {
        return response -> {
            assertFalse(response.isError(), text(response));
            check.accept(json(response));
        };
    }

    static Consumer<ToolResponse> error(String... parts) {
        return response -> {
            assertTrue(response.isError(), text(response));
            for (String part : parts) {
                assertTrue(text(response).contains(part), part + " missing in: " + text(response));
            }
        };
    }

    @Test
    void updateRealmGeneralChangesTheGivenSettings() {
        call("updateRealmGeneral", args("displayName", "After", "displayNameHtml", "<b>After</b>", "sslRequired", "ALL",
                "userManagedAccessAllowed", true, "organizationsEnabled", true, "confirm", true), ok(realm -> {
                    JsonNode general = realm.get("general");
                    assertEquals("After", general.get("displayName").asText(), general.toString());
                    assertEquals("<b>After</b>", general.get("displayNameHtml").asText());
                    assertEquals("all", general.get("sslRequired").asText());
                    assertTrue(general.get("userManagedAccessAllowed").asBoolean());
                    assertTrue(general.get("organizationsEnabled").asBoolean());
                    assertTrue(general.get("enabled").asBoolean(), "an argument not given keeps its value");
                }));

        RealmRepresentation after = current();
        assertEquals("After", after.getDisplayName());
        assertEquals("all", after.getSslRequired());
        assertEquals(realm, after.getRealm());
    }

    @Test
    void updateRealmGeneralCanDisableTheRealm() {
        call("updateRealmGeneral", args("enabled", false, "confirm", true),
                ok(realm -> assertFalse(realm.at("/general/enabled").asBoolean(), realm.toString())));

        assertFalse(current().isEnabled());
    }

    @Test
    void noChangeAsksNothingAndWritesNothing() {
        call("updateRealmGeneral", args("displayName", "Before", "enabled", true, "sslRequired", "EXTERNAL"),
                ok(realm -> assertEquals("Before", realm.at("/general/displayName").asText(), realm.toString())));

        assertEquals(List.of(), realmUpdates());
    }

    @Test
    void withoutConfirmTheRefusalListsTheChangesAndNothingChanges() {
        call("updateRealmGeneral", args("displayName", "After", "enabled", false),
                error("Change realm " + realm + ": displayName \"Before\" → \"After\"; enabled true → false.",
                        "Realm-level change.", "Call again with confirm=true to proceed."));

        assertEquals("Before", current().getDisplayName());
        assertTrue(current().isEnabled());
        assertEquals(List.of(), realmUpdates());
    }

    @Test
    void masterIsRefused() {
        call("updateRealmGeneral", Map.of("realm", "master", "displayName", "x", "confirm", true), error("master"));

        assertFalse("x".equals(keycloak.realm("master").toRepresentation().getDisplayName()));
    }

    @Test
    void unknownRealmFails() {
        call("updateRealmGeneral", Map.of("realm", "tmp-rs-none", "displayName", "x", "confirm", true), error("404"));
    }

    @Test
    void sslRequiredTakesOnlyKnownValues() {
        call("updateRealmGeneral", args("sslRequired", "bogus", "confirm", true), response -> assertTrue(response.isError()));

        assertEquals("external", current().getSslRequired());
    }

    @Test
    void updateRealmLoginChangesTheGivenSettings() {
        call("updateRealmLogin", args("registrationAllowed", true, "editUsernameAllowed", true, "rememberMe", true,
                "verifyEmail", true, "resetPasswordAllowed", true, "loginWithEmailAllowed", false, "confirm", true),
                ok(realm -> {
                    JsonNode login = realm.get("login");
                    assertTrue(login.get("registrationAllowed").asBoolean(), login.toString());
                    assertTrue(login.get("editUsernameAllowed").asBoolean());
                    assertTrue(login.get("rememberMe").asBoolean());
                    assertTrue(login.get("verifyEmail").asBoolean());
                    assertTrue(login.get("resetPasswordAllowed").asBoolean());
                    assertFalse(login.get("loginWithEmailAllowed").asBoolean());
                }));

        assertTrue(current().isEditUsernameAllowed());
    }

    @Test
    void emailAsUsernameWithDuplicateEmailsIsRefused() {
        call("updateRealmLogin", args("registrationEmailAsUsername", true, "duplicateEmailsAllowed", true, "confirm",
                true), error("registrationEmailAsUsername", "duplicateEmailsAllowed", "Nothing was changed."));

        assertFalse(current().isRegistrationEmailAsUsername());
        assertFalse(current().isDuplicateEmailsAllowed());
    }

    @Test
    void emailAsUsernameIsRefusedWhenTheRealmAllowsDuplicateEmails() {
        RealmRepresentation duplicates = new RealmRepresentation();
        duplicates.setDuplicateEmailsAllowed(true);
        kc().update(duplicates);

        call("updateRealmLogin", args("registrationEmailAsUsername", true, "confirm", true),
                error("registrationEmailAsUsername", "duplicateEmailsAllowed"));

        assertFalse(current().isRegistrationEmailAsUsername());
    }

    @Test
    void updateRealmSessionsChangesTheGivenSettings() {
        Map<String, Integer> values = new LinkedHashMap<>();
        values.put("ssoSessionIdleTimeout", 5001);
        values.put("ssoSessionMaxLifespan", 5002);
        values.put("ssoSessionIdleTimeoutRememberMe", 5003);
        values.put("ssoSessionMaxLifespanRememberMe", 5004);
        values.put("clientSessionIdleTimeout", 1005);
        values.put("clientSessionMaxLifespan", 1006);
        values.put("offlineSessionIdleTimeout", 5007);
        values.put("offlineSessionMaxLifespan", 5008);
        values.put("clientOfflineSessionIdleTimeout", 1009);
        values.put("clientOfflineSessionMaxLifespan", 1010);
        values.put("accessCodeLifespanLogin", 1011);
        values.put("accessCodeLifespanUserAction", 1012);
        Map<String, Object> args = args("offlineSessionMaxLifespanEnabled", true, "confirm", true);
        args.putAll(values);

        call("updateRealmSessions", args, ok(realm -> {
            JsonNode sessions = realm.get("sessions");
            values.forEach((field, value) -> assertEquals(value, sessions.get(field).asInt(), field + " in " + sessions));
            assertTrue(sessions.get("offlineSessionMaxLifespanEnabled").asBoolean());
        }));

        assertEquals(5001, current().getSsoSessionIdleTimeout());
    }

    @Test
    void keycloaksMessageReachesTheCallerAndNothingChanges() {
        int before = current().getClientSessionIdleTimeout();

        call("updateRealmSessions", args("clientSessionIdleTimeout", current().getSsoSessionIdleTimeout() + 1, "confirm",
                true), error("Client Session Idle Timeout cannot be greater than Realm SSO Idle Timeout"));

        assertEquals(before, current().getClientSessionIdleTimeout());
    }

    @Test
    void negativeDurationIsRefused() {
        int before = current().getSsoSessionIdleTimeout();

        call("updateRealmSessions", args("ssoSessionIdleTimeout", -1, "confirm", true),
                response -> assertTrue(response.isError(), text(response)));

        assertEquals(before, current().getSsoSessionIdleTimeout());
    }

    @Test
    void updateBruteForceChangesTheGivenSettings() {
        call("updateBruteForce", args("enabled", true, "strategy", "LINEAR", "permanentLockout", false,
                "maxTemporaryLockouts", 3, "failureFactor", 5, "waitIncrementSeconds", 120, "maxFailureWaitSeconds",
                1800, "maxDeltaTimeSeconds", 3600, "minimumQuickLoginWaitSeconds", 30, "quickLoginCheckMilliSeconds",
                500, "confirm", true), ok(realm -> {
                    JsonNode bruteForce = realm.get("bruteForce");
                    assertTrue(bruteForce.get("enabled").asBoolean(), bruteForce.toString());
                    assertEquals("LINEAR", bruteForce.get("strategy").asText());
                    assertEquals(3, bruteForce.get("maxTemporaryLockouts").asInt());
                    assertEquals(5, bruteForce.get("failureFactor").asInt());
                    assertEquals(120, bruteForce.get("waitIncrementSeconds").asInt());
                    assertEquals(1800, bruteForce.get("maxFailureWaitSeconds").asInt());
                    assertEquals(3600, bruteForce.get("maxDeltaTimeSeconds").asInt());
                    assertEquals(30, bruteForce.get("minimumQuickLoginWaitSeconds").asInt());
                    assertEquals(500, bruteForce.get("quickLoginCheckMilliSeconds").asLong());
                }));

        assertTrue(current().isBruteForceProtected());
    }

    @Test
    void failureFactorZeroAndUnknownStrategyAreRefused() {
        call("updateBruteForce", args("enabled", true, "failureFactor", 0, "confirm", true),
                response -> assertTrue(response.isError(), text(response)));
        call("updateBruteForce", args("enabled", true, "strategy", "BOGUS", "confirm", true),
                response -> assertTrue(response.isError(), text(response)));

        assertFalse(current().isBruteForceProtected());
    }

    @Test
    void updateRealmTokensChangesTheGivenSettings() {
        Map<String, Integer> values = new LinkedHashMap<>();
        values.put("refreshTokenMaxReuse", 2);
        values.put("accessTokenLifespan", 601);
        values.put("accessTokenLifespanForImplicitFlow", 602);
        values.put("accessCodeLifespan", 63);
        values.put("oauth2DeviceCodeLifespan", 604);
        values.put("oauth2DevicePollingInterval", 7);
        values.put("actionTokenGeneratedByUserLifespan", 606);
        values.put("actionTokenGeneratedByAdminLifespan", 607);
        Map<String, Object> args = args("defaultSignatureAlgorithm", "HS512", "revokeRefreshToken", true, "confirm", true);
        args.putAll(values);

        call("updateRealmTokens", args, ok(realm -> {
            JsonNode tokens = realm.get("tokens");
            values.forEach((field, value) -> assertEquals(value, tokens.get(field).asInt(), field + " in " + tokens));
            assertEquals("HS512", tokens.get("defaultSignatureAlgorithm").asText());
            assertTrue(tokens.get("revokeRefreshToken").asBoolean());
        }));

        assertEquals(601, current().getAccessTokenLifespan());
    }

    @Test
    void signatureAlgorithmWithoutAnActiveKeyIsRefused() {
        call("updateRealmTokens", args("defaultSignatureAlgorithm", "ES256", "confirm", true),
                error("ES256", "RS256", "Nothing was changed."));

        assertEquals("RS256", current().getDefaultSignatureAlgorithm());
    }

    @Test
    void devicePollingIntervalZeroIsRefused() {
        call("updateRealmTokens", args("oauth2DevicePollingInterval", 0, "confirm", true),
                response -> assertTrue(response.isError(), text(response)));

        assertEquals(5, current().getOAuth2DevicePollingInterval());
    }

    @Test
    void setPasswordPolicySetsAndRemovesThePolicy() {
        call("setPasswordPolicy", args("policy", "length(12) and notUsername", "confirm", true),
                ok(realm -> assertEquals("length(12) and notUsername", realm.get("passwordPolicy").asText(),
                        realm.toString())));
        assertEquals("length(12) and notUsername", current().getPasswordPolicy());

        call("setPasswordPolicy", args("policy", "", "confirm", true),
                ok(realm -> assertTrue(realm.get("passwordPolicy").isNull(), realm.toString())));
        assertEquals(null, current().getPasswordPolicy());
    }

    @Test
    void removingAnAbsentPolicyAsksNothing() {
        call("setPasswordPolicy", args("policy", ""), ok(realm -> assertTrue(realm.get("passwordPolicy").isNull())));

        assertEquals(List.of(), realmUpdates());
    }

    @Test
    void badPolicyGetsKeycloaksMessage() {
        call("setPasswordPolicy", args("policy", "bogus(3)", "confirm", true), error("Password policy not found"));
        call("setPasswordPolicy", args("policy", "length(abc)", "confirm", true), error("Invalid config for length"));

        assertEquals(null, current().getPasswordPolicy());
    }

    List<String> installed(String type) {
        return keycloak.serverInfo().getInfo().getThemes().get(type).stream()
                .map(ThemeInfoRepresentation::getName).sorted().toList();
    }

    @Test
    void updateRealmThemesSetsAndResetsThemes() {
        String login = installed("login").getLast();
        String email = installed("email").getFirst();

        call("updateRealmThemes", args("loginTheme", login, "emailTheme", email, "confirm", true), ok(realm -> {
            assertEquals(login, realm.at("/themes/loginTheme").asText(), realm.toString());
            assertEquals(email, realm.at("/themes/emailTheme").asText(), realm.toString());
        }));
        assertEquals(login, current().getLoginTheme());

        call("updateRealmThemes", args("loginTheme", "", "confirm", true),
                ok(realm -> assertTrue(realm.at("/themes/loginTheme").isNull(), realm.toString())));
    }

    @Test
    void unknownThemeIsRefused() {
        call("updateRealmThemes", args("loginTheme", "nonexistent", "confirm", true),
                error("Unknown login theme nonexistent", installed("login").getFirst(), "Nothing was changed."));

        assertEquals(null, current().getLoginTheme());
    }

    @Test
    void updateRealmThemesSetsTheLocales() {
        String login = installed("login").getLast();

        call("updateRealmThemes", args("loginTheme", login, "internationalizationEnabled", true, "supportedLocales",
                List.of("en", "de"), "defaultLocale", "de", "confirm", true), ok(realm -> {
                    JsonNode localization = realm.get("localization");
                    assertTrue(localization.get("internationalizationEnabled").asBoolean(), localization.toString());
                    assertEquals("[\"de\",\"en\"]", localization.get("supportedLocales").toString());
                    assertEquals("de", localization.get("defaultLocale").asText());
                }));

        call("updateRealmThemes", args("supportedLocales", List.of("de", "en")), ok(realm -> {
        }));
        assertEquals("de", current().getDefaultLocale());
    }

    @Test
    void localeChecksRefuseAndChangeNothing() {
        call("updateRealmThemes", args("supportedLocales", List.of("en", "xx-bogus"), "confirm", true),
                error("xx-bogus", "Nothing was changed."));
        call("updateRealmThemes", args("supportedLocales", List.of("en", "de"), "defaultLocale", "fr", "confirm", true),
                error("Default locale fr is not a supported locale (de, en)"));
        call("updateRealmThemes", args("internationalizationEnabled", true, "confirm", true),
                error("Internationalization needs at least one supported locale"));

        RealmRepresentation after = current();
        assertFalse(after.isInternationalizationEnabled());
        assertEquals(null, after.getSupportedLocales());
        assertEquals(null, after.getDefaultLocale());
    }

    String profileAttributes() {
        try {
            return JSON.writeValueAsString(kc().users().userProfile().getConfiguration().getAttributes());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void setUnmanagedAttributePolicySetsEachPolicyAndKeepsTheProfile() {
        String attributes = profileAttributes();

        for (String policy : List.of("ENABLED", "ADMIN_VIEW", "ADMIN_EDIT", "DISABLED")) {
            call("setUnmanagedAttributePolicy", args("policy", policy, "confirm", true), ok(realm -> {
                JsonNode shown = realm.get("unmanagedAttributePolicy");
                assertEquals("DISABLED".equals(policy) ? null : policy, shown.isNull() ? null : shown.asText(),
                        realm.toString());
            }));
            assertEquals(attributes, profileAttributes(), "the profile's attributes changed with " + policy);
        }
        assertEquals(null, kc().users().userProfile().getConfiguration().getUnmanagedAttributePolicy());
    }

    @Test
    void samePolicyAsksNothingAndAChangeListsOldAndNew() {
        call("setUnmanagedAttributePolicy", args("policy", "DISABLED"), ok(realm -> {
        }));
        assertEquals(List.of(), kc().getAdminEvents());

        call("setUnmanagedAttributePolicy", args("policy", "ADMIN_EDIT"),
                error("Change realm " + realm + ": unmanagedAttributePolicy DISABLED → ADMIN_EDIT. Realm-level change.",
                        "confirm=true"));
        assertEquals(null, kc().users().userProfile().getConfiguration().getUnmanagedAttributePolicy());
    }

    @Test
    void unknownPolicyIsRefused() {
        call("setUnmanagedAttributePolicy", args("policy", "BOGUS", "confirm", true),
                response -> assertTrue(response.isError(), text(response)));
    }
}
