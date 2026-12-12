package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.RealmSettingsToolsTest.call;
import static io.github.strengthened.keycloakmcp.tools.RealmSettingsToolsTest.error;
import static io.github.strengthened.keycloakmcp.tools.RealmSettingsToolsTest.ok;
import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.common.util.MultivaluedHashMap;
import org.keycloak.representations.idm.ComponentRepresentation;
import org.keycloak.representations.idm.GroupRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;

import com.fasterxml.jackson.databind.JsonNode;

import io.quarkus.test.junit.QuarkusTest;

/** Realm keys, default groups and SMTP settings, each test in its own throwaway realm. */
@QuarkusTest
class RealmExtrasToolsTest {

    static final String PASSWORD = "s3cret-smtp-pw";

    @Inject
    Keycloak keycloak;

    String realm;

    @BeforeEach
    void createRealm() {
        RealmRepresentation created = new RealmRepresentation();
        created.setRealm("tmp-rx-" + UUID.randomUUID());
        created.setEnabled(true);
        keycloak.realms().create(created);
        realm = created.getRealm();
    }

    @AfterEach
    void deleteRealms() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith("tmp-rx-"))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
    }

    RealmResource kc() {
        return keycloak.realm(realm);
    }

    Map<String, Object> args(Object... pairs) {
        Map<String, Object> args = new HashMap<>(Map.of("realm", realm));
        for (int i = 0; i < pairs.length; i += 2) {
            args.put((String) pairs[i], pairs[i + 1]);
        }
        return args;
    }

    /** Creates a top-level group, or a subgroup when {@code parentId} is given; returns its id. */
    String group(String name, String parentId) {
        GroupRepresentation group = new GroupRepresentation();
        group.setName(name);
        try (Response response = parentId == null ? kc().groups().add(group)
                : kc().groups().group(parentId).subGroup(group)) {
            return CreatedResponseUtil.getCreatedId(response);
        }
    }

    void storeSmtp(Map<String, String> smtp) {
        RealmRepresentation patch = new RealmRepresentation();
        patch.setSmtpServer(smtp);
        kc().update(patch);
    }

    @Test
    void getRealmShowsDefaultGroupsAndSmtpWithoutThePassword() {
        String staff = group("staff", null);
        kc().addDefaultGroup(group("interns", staff));
        kc().addDefaultGroup(staff);
        storeSmtp(Map.of("host", "mail.example.test", "port", "587", "from", "kc@example.test", "starttls", "true",
                "auth", "true", "user", "mailer", "password", PASSWORD));

        call("getRealm", args(), response -> {
            assertFalse(text(response).contains(PASSWORD), text(response));
            assertFalse(text(response).contains("**********"), text(response));
            ok(detail -> {
                assertEquals("[\"/staff\",\"/staff/interns\"]", detail.get("defaultGroups").toString());
                JsonNode smtp = detail.get("smtp");
                assertEquals("mail.example.test", smtp.get("host").asText(), smtp.toString());
                assertEquals(587, smtp.get("port").asInt());
                assertEquals("kc@example.test", smtp.get("from").asText());
                assertTrue(smtp.get("starttls").asBoolean());
                assertFalse(smtp.get("ssl").asBoolean());
                assertTrue(smtp.get("auth").asBoolean());
                assertEquals("basic", smtp.get("authType").asText());
                assertEquals("mailer", smtp.get("user").asText());
                assertTrue(smtp.get("passwordSet").asBoolean());
                assertFalse(smtp.has("password"));
            }).accept(response);
        });
    }

    @Test
    void getRealmShowsNoSmtpAndNoDefaultGroupsForANewRealm() {
        call("getRealm", args(), ok(detail -> {
            assertTrue(detail.get("smtp").isNull(), detail.toString());
            assertEquals(0, detail.get("defaultGroups").size());
        }));
    }

    @Test
    void listRealmKeysShowsEachKeyWithItsProviderName() {
        call("listRealmKeys", args(), response -> {
            assertFalse(text(response).contains("publicKey"), text(response));
            assertFalse(text(response).contains("certificate"), text(response));
            ok(keys -> {
                List<String> rows = new ArrayList<>();
                keys.forEach(key -> rows.add(key.get("use").asText() + " " + key.get("algorithm").asText() + " "
                        + key.get("status").asText() + " " + key.get("provider").asText()));
                assertEquals(List.of("ENC AES ACTIVE aes-generated", "ENC RSA-OAEP ACTIVE rsa-enc-generated",
                        "SIG HS512 ACTIVE hmac-generated-hs512", "SIG RS256 ACTIVE rsa-generated"), rows);
                JsonNode rs256 = keys.get(3);
                assertEquals("RSA", rs256.get("type").asText(), rs256.toString());
                assertEquals(100, rs256.get("priority").asInt());
                assertFalse(rs256.get("kid").asText().isEmpty());
                assertTrue(rs256.get("validTo").asText().matches("\\d{4}-\\d\\d-\\d\\dT.*Z"), rs256.toString());
                assertTrue(keys.get(2).get("validTo").isNull(), "OCT keys have no expiry");
            }).accept(response);
        });
    }

    @Test
    void listRealmKeysSortsAPassiveKeyAfterTheActiveOne() {
        ComponentRepresentation passive = new ComponentRepresentation();
        passive.setName("rsa-passive");
        passive.setProviderId("rsa-generated");
        passive.setProviderType("org.keycloak.keys.KeyProvider");
        passive.setParentId(kc().toRepresentation().getId());
        MultivaluedHashMap<String, String> config = new MultivaluedHashMap<>();
        config.putSingle("priority", "150");
        config.putSingle("active", "false");
        passive.setConfig(config);
        kc().components().add(passive).close();

        call("listRealmKeys", args(), ok(keys -> {
            List<String> rs256 = new ArrayList<>();
            keys.forEach(key -> {
                if ("RS256".equals(key.get("algorithm").asText())) {
                    rs256.add(key.get("status").asText() + " " + key.get("provider").asText() + " "
                            + key.get("priority").asInt());
                }
            });
            assertEquals(List.of("ACTIVE rsa-generated 100", "PASSIVE rsa-passive 150"), rs256);
        }));
    }

    List<String> defaultGroups() {
        return kc().getDefaultGroups().stream().map(GroupRepresentation::getPath).sorted().toList();
    }

    @Test
    void addDefaultGroupAddsASubgroup() {
        group("interns", group("staff", null));

        call("addDefaultGroup", args("path", "/staff/interns", "confirm", true),
                ok(detail -> assertEquals("[\"/staff/interns\"]", detail.get("defaultGroups").toString())));

        assertEquals(List.of("/staff/interns"), defaultGroups());
    }

    @Test
    void addDefaultGroupWithoutConfirmAsksAndChangesNothing() {
        group("staff", null);

        call("addDefaultGroup", args("path", "/staff"), error("Make group /staff a default group of realm " + realm
                + ": users created from now on join it. Realm-level change.", "confirm=true"));

        assertEquals(List.of(), defaultGroups());
    }

    @Test
    void addDefaultGroupThatIsAlreadyDefaultAsksNothing() {
        kc().addDefaultGroup(group("staff", null));

        call("addDefaultGroup", args("path", "/staff"),
                ok(detail -> assertEquals("[\"/staff\"]", detail.get("defaultGroups").toString())));
    }

    @Test
    void removeDefaultGroupRemovesIt() {
        String staff = group("staff", null);
        kc().addDefaultGroup(staff);
        kc().addDefaultGroup(group("interns", staff));

        call("removeDefaultGroup", args("path", "/staff", "confirm", true),
                ok(detail -> assertEquals("[\"/staff/interns\"]", detail.get("defaultGroups").toString())));

        assertEquals(List.of("/staff/interns"), defaultGroups());
    }

    @Test
    void removeDefaultGroupWithoutConfirmAsksAndChangesNothing() {
        kc().addDefaultGroup(group("staff", null));

        call("removeDefaultGroup", args("path", "/staff"), error("Stop making group /staff a default group of realm "
                + realm + ": users created from now on no longer join it; current members stay. Realm-level change.",
                "confirm=true"));

        assertEquals(List.of("/staff"), defaultGroups());
    }

    @Test
    void removeDefaultGroupThatIsNotDefaultAsksNothing() {
        group("staff", null);

        call("removeDefaultGroup", args("path", "/staff"),
                ok(detail -> assertEquals(0, detail.get("defaultGroups").size(), detail.toString())));
    }

    @Test
    void defaultGroupUnknownPathIsAnError() {
        call("addDefaultGroup", args("path", "/nope", "confirm", true), error("404"));
        call("removeDefaultGroup", args("path", "/nope", "confirm", true), error("404"));
    }

    @Test
    void defaultGroupsOfMasterAreRefused() {
        call("addDefaultGroup", Map.of("realm", "master", "path", "/x", "confirm", true), error("master"));
        call("removeDefaultGroup", Map.of("realm", "master", "path", "/x", "confirm", true), error("master"));
    }
}
