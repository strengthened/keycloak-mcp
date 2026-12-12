package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.UserHelpdeskToolsTest.call;
import static io.github.strengthened.keycloakmcp.tools.UserHelpdeskToolsTest.error;
import static io.github.strengthened.keycloakmcp.tools.UserHelpdeskToolsTest.ok;
import static io.github.strengthened.keycloakmcp.tools.UserHelpdeskToolsTest.okText;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.ClientResource;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.ClientScopeRepresentation;
import org.keycloak.representations.idm.ProtocolMapperRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;
import org.keycloak.representations.idm.RolesRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import com.fasterxml.jackson.databind.JsonNode;

import io.quarkus.test.junit.QuarkusTest;

/**
 * The client mapper tools in flag mode, each test in its own throwaway realm: a public client app (fullScopeAllowed
 * off), a bearer-only api with roles read and write, a SAML client, realm roles r1 and r2, and alice with every role.
 */
@QuarkusTest
class ClientMapperToolsTest {

    static final String PREFIX = "tmp-cm-";
    static final Map<String, String> TENANT = Map.of("claim.name", "tenant", "claim.value", "acme",
            "jsonType.label", "String", "access.token.claim", "true", "id.token.claim", "true",
            "userinfo.token.claim", "true");

    @Inject
    Keycloak keycloak;

    String realm;
    String alice;

    @BeforeEach
    void createRealm() {
        RealmRepresentation created = new RealmRepresentation();
        created.setRealm(PREFIX + UUID.randomUUID());
        created.setEnabled(true);
        RolesRepresentation roles = new RolesRepresentation();
        roles.setRealm(List.of(role("r1"), role("r2")));
        roles.setClient(Map.of("api", List.of(role("read"), role("write"))));
        created.setRoles(roles);
        created.setClients(List.of(client("app", "openid-connect", true, false), client("api", "openid-connect",
                false, true), client("saml-app", "saml", false, false)));
        UserRepresentation user = UserHelpdeskToolsTest.user("alice", "alice@example.org", "alice");
        user.setRealmRoles(List.of("r1", "r2"));
        user.setClientRoles(Map.of("api", List.of("read", "write")));
        created.setUsers(List.of(user));
        keycloak.realms().create(created);
        realm = created.getRealm();
        alice = kc().users().search("alice", true).getFirst().getId();
    }

    @AfterEach
    void deleteRealms() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith(PREFIX))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
    }

    static RoleRepresentation role(String name) {
        RoleRepresentation role = new RoleRepresentation();
        role.setName(name);
        return role;
    }

    static ClientRepresentation client(String clientId, String protocol, boolean publicClient, boolean bearerOnly) {
        ClientRepresentation client = new ClientRepresentation();
        client.setClientId(clientId);
        client.setProtocol(protocol);
        client.setPublicClient(publicClient);
        client.setBearerOnly(bearerOnly);
        client.setFullScopeAllowed(false);
        client.setRedirectUris(List.of("http://localhost/*"));
        return client;
    }

    RealmResource kc() {
        return keycloak.realm(realm);
    }

    ClientResource client(String clientId) {
        return kc().clients().get(kc().clients().findByClientId(clientId).getFirst().getId());
    }

    List<ProtocolMapperRepresentation> mappers(String clientId) {
        return client(clientId).getProtocolMappers().getMappers();
    }

    void addTenant(String clientId) {
        ProtocolMapperRepresentation mapper = new ProtocolMapperRepresentation();
        mapper.setName("tenant");
        mapper.setProtocol("openid-connect");
        mapper.setProtocolMapper("oidc-hardcoded-claim-mapper");
        mapper.setConfig(new HashMap<>(TENANT));
        client(clientId).getProtocolMappers().createMapper(mapper).close();
    }

    Map<String, Object> args(Object... pairs) {
        Map<String, Object> args = new HashMap<>(Map.of("realm", realm));
        for (int i = 0; i < pairs.length; i += 2) {
            args.put((String) pairs[i], pairs[i + 1]);
        }
        return args;
    }

    static JsonNode mapper(JsonNode client, String name) {
        for (JsonNode mapper : client.path("protocolMappers")) {
            if (mapper.path("name").asText().equals(name)) {
                return mapper;
            }
        }
        throw new AssertionError("no mapper " + name + " in " + client);
    }

    // Client mappers

    @Test
    void addsAClientMapper() {
        call("addClientMapper", args("clientId", "app", "name", "tenant", "mapperType", "oidc-hardcoded-claim-mapper",
                "config", TENANT), ok(client -> {
                    JsonNode tenant = mapper(client, "tenant");
                    assertEquals("oidc-hardcoded-claim-mapper", tenant.path("type").asText());
                    assertEquals("acme", tenant.path("config").path("claim.value").asText());
                }));

        assertEquals(List.of("tenant"), mappers("app").stream().map(ProtocolMapperRepresentation::getName).toList());
    }

    @Test
    void refusesADuplicateMapperName() {
        addTenant("app");

        assertAll(
                () -> call("addClientMapper", args("clientId", "app", "name", "tenant", "mapperType",
                        "oidc-hardcoded-claim-mapper", "config", TENANT), error("exists with same name")));
    }

    @Test
    void refusesAnUnknownMapperTypeOrKeyBeforeAnyWrite() {
        call("addClientMapper", args("clientId", "app", "name", "x", "mapperType", "nope", "config", Map.of()),
                error("Mapper type nope is not an openid-connect mapper type", "Nothing was changed."));
        call("addClientMapper", args("clientId", "app", "name", "x", "mapperType", "oidc-hardcoded-claim-mapper",
                "config", Map.of("claim.name", "x", "claim.nmae", "y")), error("claim.nmae", "Nothing was changed."));

        assertTrue(mappers("app").isEmpty(), mappers("app").toString());
    }

    @Test
    void updateChangesOnlyTheGivenKeys() {
        addTenant("app");

        call("updateClientMapper", args("clientId", "app", "name", "tenant", "config", Map.of("claim.value", "globex")),
                ok(client -> assertEquals("globex", mapper(client, "tenant").path("config").path("claim.value")
                        .asText())));

        Map<String, String> config = mappers("app").getFirst().getConfig();
        assertEquals("globex", config.get("claim.value"));
        assertEquals("tenant", config.get("claim.name"));
        assertEquals("true", config.get("access.token.claim"));
    }

    @Test
    void updateOrDeleteOfAnUnknownMapperFails() {
        assertAll(
                () -> call("updateClientMapper", args("clientId", "app", "name", "nope", "config", Map.of("claim.value", "x")),
                        error("Protocol mapper nope not found in client app of realm " + realm)),
                () -> call("deleteClientMapper", args("clientId", "app", "name", "nope", "confirm", true),
                        error("Protocol mapper nope not found in client app of realm " + realm)));
    }

    @Test
    void deletesAClientMapperWithConfirm() {
        addTenant("app");

        call("deleteClientMapper", args("clientId", "app", "name", "tenant"), error("confirm"));
        assertEquals(1, mappers("app").size());

        call("deleteClientMapper", args("clientId", "app", "name", "tenant", "confirm", true),
                okText("Deleted protocol mapper tenant from client app in realm " + realm));
        assertTrue(mappers("app").isEmpty(), mappers("app").toString());
    }

    @Test
    void mapperToolsRefuseSamlClientsAndMaster() {
        call("addClientMapper", args("clientId", "saml-app", "name", "tenant", "mapperType",
                "oidc-hardcoded-claim-mapper", "config", TENANT),
                error("Client saml-app is a saml client", "openid-connect clients only", "Nothing was changed."));
        assertTrue(mappers("saml-app").stream().noneMatch(m -> m.getName().equals("tenant")));

        Map<String, Object> master = args("clientId", "admin-cli", "name", "tenant", "mapperType",
                "oidc-hardcoded-claim-mapper", "config", TENANT);
        master.put("realm", "master");
        call("addClientMapper", master, error("master"));
        List<ProtocolMapperRepresentation> adminCli = keycloak.realm("master").clients().findByClientId("admin-cli")
                .getFirst().getProtocolMappers();
        assertFalse(adminCli != null && adminCli.stream().anyMatch(m -> m.getName().equals("tenant")));
    }

    // Scope mappings

    List<String> realmScope(String clientId) {
        return client(clientId).getScopeMappings().realmLevel().listAll().stream().map(RoleRepresentation::getName)
                .sorted().toList();
    }

    List<String> apiScope(String clientId) {
        String api = kc().clients().findByClientId("api").getFirst().getId();
        return client(clientId).getScopeMappings().clientLevel(api).listAll().stream().map(RoleRepresentation::getName)
                .sorted().toList();
    }

    @Test
    void addsRealmAndClientRoleScopeMappings() {
        call("addScopeMapping", args("clientId", "app", "role", "r1"),
                ok(client -> assertEquals("[\"r1\"]", client.path("scopeMappings").path("realmRoles").toString())));
        call("addScopeMapping", args("clientId", "app", "role", "read", "roleClientId", "api"), ok(client -> {
            assertEquals("[\"read\"]", client.path("scopeMappings").path("clientRoles").path("api").toString());
            assertFalse(client.path("fullScopeAllowed").asBoolean());
        }));

        assertEquals(List.of("r1"), realmScope("app"));
        assertEquals(List.of("read"), apiScope("app"));
    }

    @Test
    void addingAMappedRoleAgainChangesNothing() {
        call("addScopeMapping", args("clientId", "app", "role", "r1"), ok(client -> {
        }));
        call("addScopeMapping", args("clientId", "app", "role", "r1"), ok(client -> {
        }));

        assertEquals(List.of("r1"), realmScope("app"));
    }

    @Test
    void addingAnUnknownRoleFailsWithoutAServerError() {
        call("addScopeMapping", args("clientId", "app", "role", "nope"),
                error("Role nope not found in realm " + realm));
        call("addScopeMapping", args("clientId", "app", "role", "nope", "roleClientId", "api"),
                error("Role nope of client api not found in realm " + realm));
        call("addScopeMapping", args("clientId", "app", "role", "read", "roleClientId", "nope"),
                error("Client nope not found in realm " + realm));

        assertTrue(realmScope("app").isEmpty());
    }

    @Test
    void removesAScopeMappingWithConfirm() {
        call("addScopeMapping", args("clientId", "app", "role", "read", "roleClientId", "api"), ok(client -> {
        }));

        call("removeScopeMapping", args("clientId", "app", "role", "read", "roleClientId", "api"), error("confirm"));
        assertEquals(List.of("read"), apiScope("app"));

        call("removeScopeMapping", args("clientId", "app", "role", "read", "roleClientId", "api", "confirm", true),
                ok(client -> assertEquals("{}", client.path("scopeMappings").path("clientRoles").toString())));
        assertTrue(apiScope("app").isEmpty());
    }

    @Test
    void removingARoleThatIsNotMappedFails() {
        assertAll(
                () -> call("removeScopeMapping", args("clientId", "app", "role", "r2", "confirm", true),
                        error("Role r2 is not a scope mapping of client app in realm " + realm, "Nothing was changed.")),
                () -> call("removeScopeMapping",
                        args("clientId", "app", "role", "write", "roleClientId", "api", "confirm", true),
                        error("Role write of client api is not a scope mapping of client app in realm " + realm)));
    }

    @Test
    void scopeMappingToolsRefuseSamlClientsAndMaster() {
        call("addScopeMapping", args("clientId", "saml-app", "role", "r1"), error("Client saml-app is a saml client"));
        assertTrue(realmScope("saml-app").isEmpty());

        Map<String, Object> master = args("clientId", "admin-cli", "role", "admin");
        master.put("realm", "master");
        call("addScopeMapping", master, error("master"));
    }

    // Example tokens

    void mapApiRead() {
        String api = kc().clients().findByClientId("api").getFirst().getId();
        client("app").getScopeMappings().clientLevel(api)
                .add(List.of(kc().clients().get(api).roles().get("read").toRepresentation()));
    }

    void addOptionalScope(String name) {
        ClientScopeRepresentation scope = new ClientScopeRepresentation();
        scope.setName(name);
        scope.setProtocol("openid-connect");
        scope.setAttributes(Map.of("include.in.token.scope", "true"));
        String id;
        try (var response = kc().clientScopes().create(scope)) {
            id = CreatedResponseUtil.getCreatedId(response);
        }
        client("app").addOptionalClientScope(id);
    }

    @Test
    void exampleAccessTokenShowsTheMappedRolesAndClaims() {
        addTenant("app");
        mapApiRead();

        call("getExampleToken", args("clientId", "app", "userId", alice), ok(token -> {
            assertEquals("Bearer", token.path("typ").asText());
            assertEquals("[\"read\"]", token.path("resource_access").path("api").path("roles").toString());
            assertFalse(token.has("realm_access"), token.toString());
            assertEquals("acme", token.path("tenant").asText());
            assertEquals("alice", token.path("preferred_username").asText());
        }));
    }

    @Test
    void exampleIdTokenAndUserinfo() {
        addTenant("app");

        call("getExampleToken", args("clientId", "app", "userId", alice, "kind", "ID"), ok(token -> {
            assertEquals("ID", token.path("typ").asText());
            assertEquals("acme", token.path("tenant").asText());
        }));
        call("getExampleToken", args("clientId", "app", "userId", alice, "kind", "USERINFO"), ok(token -> {
            assertEquals(alice, token.path("sub").asText());
            assertEquals("acme", token.path("tenant").asText());
            assertFalse(token.has("typ"), token.toString());
        }));
    }

    @Test
    void scopeAddsAnOptionalClientScope() {
        addOptionalScope("extra");

        call("getExampleToken", args("clientId", "app", "userId", alice, "scope", List.of("openid", "extra")),
                ok(token -> assertTrue(List.of(token.path("scope").asText().split(" ")).contains("extra"),
                        token.toString())));
        call("getExampleToken", args("clientId", "app", "userId", alice), ok(token -> assertFalse(
                List.of(token.path("scope").asText().split(" ")).contains("extra"), token.toString())));
    }

    @Test
    void exampleTokenRefusesAnUnknownScopeUserOrSamlClient() {
        addOptionalScope("extra");

        assertAll(
                () -> call("getExampleToken", args("clientId", "app", "userId", alice, "scope", List.of("nope")),
                        error("nope", "not a client scope of client app", "extra")),
                () -> call("getExampleToken", args("clientId", "app", "userId", UUID.randomUUID().toString()), error("404")),
                () -> call("getExampleToken", args("clientId", "saml-app", "userId", alice),
                        error("Client saml-app is a saml client")));
    }
}
