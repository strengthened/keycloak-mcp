package io.github.strengthened.keycloakmcp.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.keycloak.representations.idm.RealmRepresentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.quarkiverse.mcp.server.ToolCallException;

class RealmChangesTest {

    static RealmRepresentation realm() {
        RealmRepresentation realm = new RealmRepresentation();
        realm.setRealm("acme");
        realm.setDisplayName("ACME");
        realm.setEnabled(true);
        realm.setSslRequired("external");
        realm.setAccessTokenLifespan(300);
        realm.setSupportedLocales(Set.of("de", "en"));
        return realm;
    }

    static Map<String, Object> patch(Object... pairs) {
        Map<String, Object> patch = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            patch.put((String) pairs[i], pairs[i + 1]);
        }
        return patch;
    }

    @Test
    void keepsOnlyChangedFieldsInPatchOrder() {
        RealmChanges changes = RealmChanges.of(realm(),
                patch("enabled", true, "sslRequired", "all", "displayName", "ACME", "accessTokenLifespan", 600));

        assertEquals(List.of("sslRequired", "accessTokenLifespan"), changes.fields());
        assertEquals(Map.of("sslRequired", "all", "accessTokenLifespan", 600), changes.patch());
    }

    @Test
    void noChangeIsEmpty() {
        assertTrue(RealmChanges.of(realm(), patch("displayName", "ACME", "enabled", true)).isEmpty());
    }

    @Test
    void comparesListsAsSets() {
        assertTrue(RealmChanges.of(realm(), patch("supportedLocales", List.of("en", "de"))).isEmpty());
        assertEquals(List.of("supportedLocales"),
                RealmChanges.of(realm(), patch("supportedLocales", List.of("en"))).fields());
    }

    @Test
    void bodySetsOnlyTheChangedFields() {
        RealmRepresentation body = RealmChanges.of(realm(), patch("displayName", "ACME", "accessTokenLifespan", 600))
                .body();

        JsonNode sent = new ObjectMapper().setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL).valueToTree(body);
        assertEquals("{\"accessTokenLifespan\":600}", sent.toString());
    }

    @Test
    void questionListsOldAndNewValues() {
        RealmChanges changes = RealmChanges.of(realm(),
                patch("displayName", "Acme Corp", "enabled", false, "displayNameHtml", "<b>Acme</b>"));

        assertEquals("Change realm acme: displayName \"ACME\" → \"Acme Corp\"; enabled true → false; "
                + "displayNameHtml (none) → \"<b>Acme</b>\". Realm-level change.", changes.question("acme"));
    }

    @Test
    void readBackPassesWhenEveryValueStuck() {
        RealmChanges changes = RealmChanges.of(realm(), patch("accessTokenLifespan", 600));
        RealmRepresentation after = realm();
        after.setAccessTokenLifespan(600);

        assertDoesNotThrow(() -> changes.requireApplied(after));
    }

    @Test
    void readBackNamesWhatDidNotStick() {
        RealmChanges changes = RealmChanges.of(realm(),
                patch("accessTokenLifespan", 600, "displayName", "Acme Corp"));
        RealmRepresentation after = realm();
        after.setDisplayName("Acme Corp");

        ToolCallException e = assertThrows(ToolCallException.class, () -> changes.requireApplied(after));
        assertEquals("Keycloak did not apply accessTokenLifespan (asked 600, still 300). Applied: displayName.",
                e.getMessage());
    }

    @Test
    void emptyTextIsUnset() {
        assertTrue(RealmChanges.of(realm(), patch("passwordPolicy", "")).isEmpty());
        RealmRepresentation policy = realm();
        policy.setPasswordPolicy("length(12)");
        RealmChanges clear = RealmChanges.of(policy, patch("passwordPolicy", ""));

        assertEquals("Change realm acme: passwordPolicy \"length(12)\" → (none). Realm-level change.",
                clear.question("acme"));
        clear.requireApplied(realm());
    }
}
