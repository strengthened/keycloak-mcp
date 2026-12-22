package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.ConfirmElicitationTest.accepts;
import static io.github.strengthened.keycloakmcp.tools.ConfirmElicitationTest.answer;
import static io.github.strengthened.keycloakmcp.tools.ConfirmElicitationTest.awaitElicitation;
import static io.github.strengthened.keycloakmcp.tools.ConfirmElicitationTest.declines;
import static io.github.strengthened.keycloakmcp.tools.ConfirmElicitationTest.elicitingClient;
import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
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
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.ClientScopeRepresentation;
import org.keycloak.representations.idm.FederatedIdentityRepresentation;
import org.keycloak.representations.idm.GroupRepresentation;
import org.keycloak.representations.idm.IdentityProviderMapperRepresentation;
import org.keycloak.representations.idm.IdentityProviderRepresentation;
import org.keycloak.representations.idm.OrganizationRepresentation;
import org.keycloak.representations.idm.ProtocolMapperRepresentation;
import org.keycloak.representations.idm.RealmEventsConfigRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.RequiredActionProviderRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import io.github.strengthened.keycloakmcp.FakeKeys;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/**
 * With {@code MCP_CONFIRM_MODE=elicit}: every confirmation other than deleteUser's sends a dialog that names its
 * target and realm, and a decline leaves Keycloak unchanged.
 */
@QuarkusTest
@TestProfile(ElicitProfile.class)
class ConfirmElicitationToolsTest {

    @Inject
    Keycloak keycloak;

    RealmResource acme() {
        return keycloak.realm("acme");
    }

    static String tmp() {
        return "tmp-cf-" + UUID.randomUUID();
    }

    @AfterEach
    void deleteThrowaways() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith("tmp-cf-"))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
        acme().clients().findAll().stream().filter(c -> c.getClientId().startsWith("tmp-cf-"))
                .forEach(c -> acme().clients().get(c.getId()).remove());
        acme().users().search("tmp-cf-", 0, 1000).stream().filter(u -> u.getUsername().startsWith("tmp-cf-"))
                .forEach(u -> acme().users().delete(u.getId()).close());
        acme().roles().list().stream().filter(r -> r.getName().startsWith("tmp-cf-"))
                .forEach(r -> acme().roles().deleteRole(r.getName()));
        acme().groups().groups(null, 0, 1000, true).stream().filter(g -> g.getName().startsWith("tmp-cf-"))
                .forEach(g -> acme().groups().group(g.getId()).remove());
        acme().identityProviders().findAll().stream().filter(p -> p.getAlias().startsWith("tmp-cf-"))
                .forEach(p -> acme().identityProviders().get(p.getAlias()).remove());
        AuthenticationFlowToolsTest.restoreBindings(acme(), "tmp-cf-");
        acme().flows().getFlows().stream().filter(f -> f.getAlias().startsWith("tmp-cf-"))
                .forEach(f -> acme().flows().deleteFlow(f.getId()));
        List<String> defaults = acme().getDefaultDefaultClientScopes().stream()
                .filter(s -> s.getName().startsWith("tmp-cf-")).map(ClientScopeRepresentation::getId).toList();
        defaults.forEach(id -> acme().removeDefaultDefaultClientScope(id));
        acme().clientScopes().findAll().stream().filter(s -> s.getName().startsWith("tmp-cf-"))
                .forEach(s -> acme().clientScopes().get(s.getId()).remove());
    }

    String createRealm() {
        RealmRepresentation realm = new RealmRepresentation();
        realm.setRealm(tmp());
        realm.setEnabled(true);
        keycloak.realms().create(realm);
        return realm.getRealm();
    }

    boolean realmExists(String name) {
        return keycloak.realms().findAll().stream().anyMatch(r -> r.getRealm().equals(name));
    }

    String createClient() {
        ClientRepresentation client = new ClientRepresentation();
        client.setClientId(tmp());
        client.setPublicClient(false);
        client.setServiceAccountsEnabled(true);
        client.setStandardFlowEnabled(false);
        acme().clients().create(client).close();
        return client.getClientId();
    }

    String clientUuid(String clientId) {
        return acme().clients().findByClientId(clientId).getFirst().getId();
    }

    boolean clientExists(String clientId) {
        return !acme().clients().findByClientId(clientId).isEmpty();
    }

    String createScope() {
        ClientScopeRepresentation scope = new ClientScopeRepresentation();
        scope.setName(tmp());
        scope.setProtocol("openid-connect");
        try (var response = acme().clientScopes().create(scope)) {
            CreatedResponseUtil.getCreatedId(response);
        }
        return scope.getName();
    }

    ClientScopeRepresentation scope(String name) {
        return acme().clientScopes().findAll().stream().filter(s -> s.getName().equals(name)).findFirst().orElse(null);
    }

    String createProvider() {
        IdentityProviderRepresentation provider = new IdentityProviderRepresentation();
        provider.setAlias(tmp());
        provider.setProviderId("oidc");
        provider.setEnabled(true);
        provider.setConfig(new HashMap<>(Map.of("clientId", "acme-broker", "authorizationUrl",
                "https://idp.example/auth", "tokenUrl", "https://idp.example/token")));
        acme().identityProviders().create(provider).close();
        return provider.getAlias();
    }

    boolean providerExists(String alias) {
        return acme().identityProviders().findAll().stream().anyMatch(p -> p.getAlias().equals(alias));
    }

    String addProviderMapper(String alias) {
        IdentityProviderMapperRepresentation mapper = new IdentityProviderMapperRepresentation();
        mapper.setName("department");
        mapper.setIdentityProviderAlias(alias);
        mapper.setIdentityProviderMapper("hardcoded-attribute-idp-mapper");
        mapper.setConfig(new HashMap<>(Map.of("attribute", "department", "attribute.value", "sales", "syncMode",
                "INHERIT")));
        acme().identityProviders().get(alias).addMapper(mapper).close();
        return mapper.getName();
    }

    boolean providerMapperExists(String alias, String name) {
        return acme().identityProviders().get(alias).getMappers().stream().anyMatch(m -> m.getName().equals(name));
    }

    @Test
    void createRealmDeclined() {
        String realm = "tmp-cf-" + UUID.randomUUID();

        declines("createRealm", Map.of("realm", realm), realm);

        assertFalse(realmExists(realm));
    }

    @Test
    void deleteRealmDeclined() {
        String realm = createRealm();

        declines("deleteRealm", Map.of("realm", realm), realm);

        assertTrue(realmExists(realm));
    }

    @Test
    void deleteClientDeclined() {
        String clientId = createClient();

        declines("deleteClient", Map.of("realm", "acme", "clientId", clientId), clientId, "acme");

        assertTrue(clientExists(clientId));
    }

    @Test
    void getClientSecretDeclined() {
        String clientId = createClient();
        String before = acme().clients().get(clientUuid(clientId)).getSecret().getValue();

        declines("getClientSecret", Map.of("realm", "acme", "clientId", clientId), clientId, "acme");

        assertEquals(before, acme().clients().get(clientUuid(clientId)).getSecret().getValue());
    }

    @Test
    void regenerateClientSecretDeclined() {
        String clientId = createClient();
        String before = acme().clients().get(clientUuid(clientId)).getSecret().getValue();

        declines("regenerateClientSecret", Map.of("realm", "acme", "clientId", clientId), clientId, "acme");

        assertEquals(before, acme().clients().get(clientUuid(clientId)).getSecret().getValue());
    }

    @Test
    void deleteRealmRoleDeclined() {
        RoleRepresentation role = new RoleRepresentation();
        role.setName(tmp());
        acme().roles().create(role);

        declines("deleteRealmRole", Map.of("realm", "acme", "name", role.getName()), role.getName(), "acme");

        assertTrue(acme().roles().list().stream().anyMatch(r -> r.getName().equals(role.getName())));
    }

    String jdoeId() {
        return acme().users().searchByUsername("jdoe", true).getFirst().getId();
    }

    /** A realm role that holds a realm role that holds the given realm-management role. */
    String createRoleCarrying(String adminRole) {
        RoleRepresentation inner = new RoleRepresentation();
        inner.setName(tmp());
        acme().roles().create(inner);
        RoleRepresentation outer = new RoleRepresentation();
        outer.setName(tmp());
        acme().roles().create(outer);
        String rm = clientUuid("realm-management");
        acme().roles().get(inner.getName())
                .addComposites(List.of(acme().clients().get(rm).roles().get(adminRole).toRepresentation()));
        acme().roles().get(outer.getName())
                .addComposites(List.of(acme().roles().get(inner.getName()).toRepresentation()));
        return outer.getName();
    }

    boolean holds(String userId, String role) {
        return acme().users().get(userId).roles().realmLevel().listAll().stream()
                .anyMatch(r -> r.getName().equals(role));
    }

    @Test
    void assignRoleCarryingAdminRolesDeclinedThenAccepted() {
        String role = createRoleCarrying("realm-admin");
        String userId = jdoeId();
        Map<String, Object> args = Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "role", role);

        declines("assignRealmRole", args, role, userId, "acme", "realm-admin");
        assertFalse(holds(userId, role));

        accepts("assignRealmRole", args);
        assertTrue(holds(userId, role));
    }

    @Test
    void grantDialogsNameTheUser() {
        String role = createRoleCarrying("manage-users");
        String path = createGroup();
        acme().groups().group(acme().getGroupByPath(path).getId()).roles().realmLevel()
                .add(List.of(acme().roles().get(role).toRepresentation()));
        String userId = jdoeId();
        String user = "user jdoe (" + userId + ")";

        declines("assignRealmRole", Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "role", role),
                user);
        assertFalse(holds(userId, role));
        declines("addUserToGroup", Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "path", path),
                user);
        assertFalse(isMember(userId, path));
    }

    @Test
    void assigningAnOrdinaryRoleSendsNoDialog() {
        RoleRepresentation role = new RoleRepresentation();
        role.setName(tmp());
        acme().roles().create(role);
        String userId = jdoeId();
        McpStreamableTestClient client = elicitingClient();

        client.when()
                .toolsCall("assignRealmRole",
                        Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "role", role.getName()),
                        response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();

        assertEquals(List.of(), client.snapshot().requests());
        client.disconnect();
        assertTrue(holds(userId, role.getName()));
    }

    String createGroup() {
        GroupRepresentation group = new GroupRepresentation();
        group.setName(tmp());
        acme().groups().add(group).close();
        return "/" + group.getName();
    }

    boolean isMember(String userId, String path) {
        return acme().users().get(userId).groups().stream().anyMatch(g -> g.getPath().equals(path));
    }

    @Test
    void joiningAGroupWithAnAdminCompositeDeclinedThenAccepted() {
        String path = createGroup();
        String role = createRoleCarrying("manage-users");
        acme().groups().group(acme().getGroupByPath(path).getId()).roles().realmLevel()
                .add(List.of(acme().roles().get(role).toRepresentation()));
        String userId = jdoeId();
        Map<String, Object> args = Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "path", path);

        declines("addUserToGroup", args, path, userId, "acme", "manage-users");
        assertFalse(isMember(userId, path));

        accepts("addUserToGroup", args);
        assertTrue(isMember(userId, path));
    }

    @Test
    void movingUnderAnAdminGroupDeclinedThenAccepted() {
        String parent = createGroup();
        String path = createGroup();
        String role = createRoleCarrying("manage-users");
        acme().groups().group(acme().getGroupByPath(parent).getId()).roles().realmLevel()
                .add(List.of(acme().roles().get(role).toRepresentation()));
        Map<String, Object> args = Map.of("realm", "acme", "path", path, "parentPath", parent);

        declines("moveGroup", args, path, parent, "acme", "manage-users");
        assertTrue(acme().getGroupByPath(path).getParentId() == null);

        accepts("moveGroup", args);
        assertEquals(parent + path, acme().getGroupByPath(parent + path).getPath());
    }

    @Test
    void mappingAnAdminRoleToAGroupDeclinedThenAccepted() {
        String path = createGroup();
        String role = createRoleCarrying("manage-users");
        Map<String, Object> args = Map.of("realm", "acme", "path", path, "role", role);

        declines("assignGroupRole", args, role, path, "acme", "Every member gains it", "manage-users");
        assertTrue(acme().groups().group(acme().getGroupByPath(path).getId()).roles().realmLevel().listAll().isEmpty());

        accepts("assignGroupRole", args);
        assertEquals(role, acme().groups().group(acme().getGroupByPath(path).getId()).roles().realmLevel().listAll()
                .getFirst().getName());
    }

    @Test
    void addingAnAdminCompositeDeclinedThenAccepted() {
        RoleRepresentation role = new RoleRepresentation();
        role.setName(tmp());
        acme().roles().create(role);
        String carrier = createRoleCarrying("manage-users");
        Map<String, Object> args = Map.of("realm", "acme", "role", role.getName(), "composite", carrier);

        declines("addCompositeRole", args, role.getName(), carrier, "acme", "Every holder", "manage-users");
        assertTrue(acme().roles().get(role.getName()).getRoleComposites().isEmpty());

        accepts("addCompositeRole", args);
        assertEquals(carrier, acme().roles().get(role.getName()).getRoleComposites().iterator().next().getName());
    }

    @Test
    void deleteClientRoleDeclined() {
        String clientId = createClient();
        RoleRepresentation role = new RoleRepresentation();
        role.setName("tmp-role");
        acme().clients().get(clientUuid(clientId)).roles().create(role);

        declines("deleteClientRole", Map.of("realm", "acme", "clientId", clientId, "name", "tmp-role"), "tmp-role",
                clientId, "acme", "Irreversible");

        assertEquals("tmp-role", acme().clients().get(clientUuid(clientId)).roles().get("tmp-role").toRepresentation()
                .getName());
    }

    @Test
    void assigningAnAdminClientRoleDeclinedThenAccepted() {
        String userId = jdoeId();
        String rm = clientUuid("realm-management");
        Map<String, Object> args = Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "clientId",
                "realm-management", "role", "view-events");

        declines("assignClientRole", args, "view-events", userId, "acme");
        assertTrue(acme().users().get(userId).roles().clientLevel(rm).listAll().stream()
                .noneMatch(r -> r.getName().equals("view-events")));

        accepts("assignClientRole", args);
        acme().users().get(userId).roles().clientLevel(rm)
                .remove(List.of(acme().clients().get(rm).roles().get("view-events").toRepresentation()));
    }

    @Test
    void joiningAnOrdinaryGroupSendsNoDialog() {
        String path = createGroup();
        String userId = jdoeId();
        McpStreamableTestClient client = elicitingClient();

        client.when()
                .toolsCall("addUserToGroup",
                        Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe", "path", path),
                        response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();

        assertEquals(List.of(), client.snapshot().requests());
        client.disconnect();
        assertTrue(isMember(userId, path));
    }

    @Test
    void deletePasswordDialogSaysTheUserCannotLogInWithAPassword() {
        String realm = createRealm();
        RealmResource kc = keycloak.realm(realm);
        kc.users().create(UserHelpdeskToolsTest.user("alice", "alice@example.org", "alice")).close();
        String userId = kc.users().search("alice", true).getFirst().getId();
        String passwordId = kc.users().get(userId).credentials().getFirst().getId();

        declines("deleteUserCredential", Map.of("realm", realm, "userId", userId, "expectedUsername", "alice",
                "credentialId", passwordId), "password", passwordId, "alice", userId, realm,
                "cannot log in with a password");

        assertEquals(1, kc.users().get(userId).credentials().size());
    }

    @Test
    void linkAndUnlinkFederatedIdentityDialogsNameTheAccount() {
        String realm = createRealm();
        RealmResource kc = keycloak.realm(realm);
        IdentityProviderRepresentation provider = new IdentityProviderRepresentation();
        provider.setAlias("corp");
        provider.setProviderId("oidc");
        provider.setConfig(Map.of("clientId", "x", "clientSecret", "y", "authorizationUrl",
                "https://corp.example.org/a", "tokenUrl", "https://corp.example.org/t"));
        kc.identityProviders().create(provider).close();
        kc.users().create(UserHelpdeskToolsTest.user("alice", "alice@example.org", "alice")).close();
        kc.users().create(UserHelpdeskToolsTest.user("bob", "bob@example.org", null)).close();
        String alice = kc.users().search("alice", true).getFirst().getId();
        String bob = kc.users().search("bob", true).getFirst().getId();

        declines("linkUserFederatedIdentity",
                Map.of("realm", realm, "userId", alice, "expectedUsername", "alice", "provider", "corp",
                        "externalUserId", "ext-1", "externalUsername", "alice.c"),
                "alice", alice, "corp", "ext-1", "alice.c", realm, "sign in as");
        assertEquals(0, kc.users().get(alice).getFederatedIdentity().size());

        FederatedIdentityRepresentation link = new FederatedIdentityRepresentation();
        link.setUserId("ext-2");
        link.setUserName("bob.c");
        kc.users().get(bob).addFederatedIdentity("corp", link).close();
        declines("unlinkUserFederatedIdentity",
                Map.of("realm", realm, "userId", bob, "expectedUsername", "bob", "provider", "corp"), "bob", bob,
                "corp", "ext-2", realm, "may be unable to sign in");
        assertEquals(1, kc.users().get(bob).getFederatedIdentity().size());
    }

    @Test
    void revokeUserConsentDialogNamesTheClient() {
        String realm = createRealm();
        RealmResource kc = keycloak.realm(realm);
        ClientRepresentation app = new ClientRepresentation();
        app.setClientId("app");
        app.setPublicClient(true);
        app.setDirectAccessGrantsEnabled(true);
        kc.clients().create(app).close();
        kc.users().create(UserHelpdeskToolsTest.user("alice", "alice@example.org", "alice")).close();
        String alice = kc.users().search("alice", true).getFirst().getId();
        SessionToolsTest.tokenRequest(realm, Map.of("grant_type", "password", "client_id", "app", "username", "alice",
                "password", "alice", "scope", "openid offline_access"));

        declines("revokeUserConsent",
                Map.of("realm", realm, "userId", alice, "expectedUsername", "alice", "clientId", "app"), "alice",
                alice, "app", realm, "offline tokens");
        assertEquals(1, kc.users().get(alice).getConsents().size());
    }

    @Test
    void deleteClientMapperDeclined() {
        ClientRepresentation client = new ClientRepresentation();
        client.setClientId(tmp());
        String id;
        try (var response = acme().clients().create(client)) {
            id = CreatedResponseUtil.getCreatedId(response);
        }
        ProtocolMapperRepresentation mapper = new ProtocolMapperRepresentation();
        mapper.setName("tier");
        mapper.setProtocol("openid-connect");
        mapper.setProtocolMapper("oidc-hardcoded-claim-mapper");
        mapper.setConfig(Map.of("claim.name", "tier", "claim.value", "gold", "access.token.claim", "true"));
        acme().clients().get(id).getProtocolMappers().createMapper(mapper).close();

        declines("deleteClientMapper", Map.of("realm", "acme", "clientId", client.getClientId(), "name", "tier"),
                "tier", client.getClientId(), "acme", "leaves the client's tokens");

        assertTrue(acme().clients().get(id).getProtocolMappers().getMappers().stream()
                .anyMatch(m -> m.getName().equals("tier")));
    }

    @Test
    void removeScopeMappingDeclined() {
        RoleRepresentation role = new RoleRepresentation();
        role.setName(tmp());
        acme().roles().create(role);
        ClientRepresentation client = new ClientRepresentation();
        client.setClientId(tmp());
        client.setFullScopeAllowed(false);
        String id;
        try (var response = acme().clients().create(client)) {
            id = CreatedResponseUtil.getCreatedId(response);
        }
        acme().clients().get(id).getScopeMappings().realmLevel()
                .add(List.of(acme().roles().get(role.getName()).toRepresentation()));

        declines("removeScopeMapping", Map.of("realm", "acme", "clientId", client.getClientId(), "role",
                role.getName()), role.getName(), client.getClientId(), "acme", "stop carrying it");

        assertTrue(acme().clients().get(id).getScopeMappings().realmLevel().listAll().stream()
                .anyMatch(r -> r.getName().equals(role.getName())));
    }

    @Test
    void clearAllLockoutsDialogNamesTheRealm() {
        String realm = createRealm();

        assertAll(() -> declines("clearAllLockouts", Map.of("realm", realm), realm, "every user", "try again at once"));
    }

    @Test
    void deleteGroupDeclinedThenAccepted() {
        GroupRepresentation group = new GroupRepresentation();
        group.setName(tmp());
        acme().groups().add(group).close();
        String path = "/" + group.getName();

        declines("deleteGroup", Map.of("realm", "acme", "path", path), path, "acme");
        assertTrue(acme().groups().groups(group.getName(), 0, 10).stream().anyMatch(g -> g.getPath().equals(path)));

        accepts("deleteGroup", Map.of("realm", "acme", "path", path));
        assertFalse(acme().groups().groups(group.getName(), 0, 10).stream().anyMatch(g -> g.getPath().equals(path)));
    }

    @Test
    void deleteClientScopeDeclined() {
        String name = createScope();

        declines("deleteClientScope", Map.of("realm", "acme", "name", name), name, "acme");

        assertTrue(scope(name) != null);
    }

    @Test
    void setRealmDefaultClientScopeDeclined() {
        String name = createScope();

        declines("setRealmDefaultClientScope", Map.of("realm", "acme", "name", name, "type", "DEFAULT"), name,
                "DEFAULT", "acme");

        assertFalse(acme().getDefaultDefaultClientScopes().stream().anyMatch(s -> s.getName().equals(name)));
    }

    @Test
    void deleteClientScopeMapperDeclined() {
        String name = createScope();
        ProtocolMapperRepresentation mapper = new ProtocolMapperRepresentation();
        mapper.setName("tier");
        mapper.setProtocol("openid-connect");
        mapper.setProtocolMapper("oidc-hardcoded-claim-mapper");
        mapper.setConfig(Map.of("claim.name", "tier", "claim.value", "gold", "access.token.claim", "true"));
        acme().clientScopes().get(scope(name).getId()).getProtocolMappers().createMapper(mapper).close();

        declines("deleteClientScopeMapper", Map.of("realm", "acme", "scope", name, "name", "tier"), "tier", name,
                "acme");

        assertTrue(acme().clientScopes().get(scope(name).getId()).getProtocolMappers().getMappers().stream()
                .anyMatch(m -> m.getName().equals("tier")));
    }

    @Test
    void deleteIdentityProviderDeclined() {
        String alias = createProvider();

        declines("deleteIdentityProvider", Map.of("realm", "acme", "alias", alias), alias, "acme");

        assertTrue(providerExists(alias));
    }

    @Test
    void importIdentityProviderConfigDeclinedThenAccepted() {
        String url = "http://localhost:8080/realms/acme/.well-known/openid-configuration";
        Map<String, Object> args = Map.of("realm", "acme", "providerId", "oidc", "url", url);

        declines("importIdentityProviderConfig", args, url, "acme");
        accepts("importIdentityProviderConfig", args);
    }

    @Test
    void reloadIdentityProviderKeysFetchesNothingUntilAccepted() throws Exception {
        try (FakeKeys keys = new FakeKeys()) {
            String alias = createProvider();
            IdentityProviderRepresentation provider = acme().identityProviders().get(alias).toRepresentation();
            provider.getConfig().put("useJwksUrl", "true");
            provider.getConfig().put("jwksUrl", keys.url());
            acme().identityProviders().get(alias).update(provider);
            Map<String, Object> args = Map.of("realm", "acme", "alias", alias);

            declines("reloadIdentityProviderKeys", args, keys.url(), alias, "acme");
            assertEquals(0, keys.requests());

            accepts("reloadIdentityProviderKeys", args);
            assertTrue(keys.requests() > 0);
        }
    }

    @Test
    void reloadIdentityProviderKeysRefusesAProviderChangedWhileAsking() throws Exception {
        try (FakeKeys confirmed = new FakeKeys(); FakeKeys swapped = new FakeKeys()) {
            String alias = createProvider();
            useKeysUrl(alias, confirmed.url());
            McpStreamableTestClient client = elicitingClient();
            var pending = client.when()
                    .toolsCall("reloadIdentityProviderKeys", Map.of("realm", "acme", "alias", alias), response -> {
                        assertTrue(response.isError(), text(response));
                        assertEquals("Identity provider " + alias
                                + " changed while you were asked to confirm. Nothing was reloaded.", text(response));
                    });
            var request = awaitElicitation(client);

            useKeysUrl(alias, swapped.url());
            answer(client, request, "accept", true);

            pending.thenAssertResults();
            client.disconnect();
            assertEquals(0, confirmed.requests() + swapped.requests());
        }
    }

    void useKeysUrl(String alias, String url) {
        IdentityProviderRepresentation provider = acme().identityProviders().get(alias).toRepresentation();
        provider.getConfig().put("useJwksUrl", "true");
        provider.getConfig().put("jwksUrl", url);
        acme().identityProviders().get(alias).update(provider);
    }

    @Test
    void deleteIdentityProviderMapperDeclinedThenAccepted() {
        String alias = createProvider();
        String name = addProviderMapper(alias);
        Map<String, Object> args = Map.of("realm", "acme", "alias", alias, "name", name);

        declines("deleteIdentityProviderMapper", args, name, alias, "acme");
        assertTrue(providerMapperExists(alias, name));

        accepts("deleteIdentityProviderMapper", args);
        assertFalse(providerMapperExists(alias, name));
    }

    @Test
    void disablingAProviderDeclinedThenAccepted() {
        String alias = createProvider();
        Map<String, Object> args = Map.of("realm", "acme", "alias", alias, "enabled", false);

        declines("updateIdentityProvider", args, alias, "acme");
        assertTrue(acme().identityProviders().get(alias).toRepresentation().isEnabled());

        accepts("updateIdentityProvider", args);
        assertFalse(acme().identityProviders().get(alias).toRepresentation().isEnabled());
    }

    /** A throwaway realm with organizations on, holding the organization {@code name}; returns the realm. */
    String createOrganizationRealm(String name) {
        RealmRepresentation realm = new RealmRepresentation();
        realm.setRealm(tmp());
        realm.setEnabled(true);
        realm.setOrganizationsEnabled(true);
        keycloak.realms().create(realm);
        OrganizationRepresentation org = new OrganizationRepresentation();
        org.setName(name);
        org.setEnabled(true);
        try (var response = keycloak.realm(realm.getRealm()).organizations().create(org)) {
            CreatedResponseUtil.getCreatedId(response);
        }
        return realm.getRealm();
    }

    OrganizationRepresentation organization(String realm, String name) {
        return keycloak.realm(realm).organizations().search(name, true, 0, 1).getFirst();
    }

    @Test
    void disablingAnOrganizationDeclinedThenAccepted() {
        String realm = createOrganizationRealm("Acme");
        Map<String, Object> args = Map.of("realm", realm, "organization", "Acme", "enabled", false);

        declines("updateOrganization", args, "organization Acme (" + organization(realm, "Acme").getId() + ")",
                realm, "skips it at sign-in", "read-only");
        assertTrue(organization(realm, "Acme").isEnabled());

        accepts("updateOrganization", args);
        assertFalse(organization(realm, "Acme").isEnabled());
    }

    @Test
    void removingAnOrganizationMemberDeclinedThenAccepted() {
        String realm = createOrganizationRealm("Acme");
        String org = organization(realm, "Acme").getId();
        UserRepresentation user = new UserRepresentation();
        user.setUsername("alice");
        user.setEnabled(true);
        String alice;
        try (var response = keycloak.realm(realm).users().create(user)) {
            alice = CreatedResponseUtil.getCreatedId(response);
        }
        keycloak.realm(realm).organizations().get(org).members().addMember(alice).close();
        Map<String, Object> args = Map.of("realm", realm, "organization", "Acme", "userId", alice, "expectedUsername",
                "alice");

        declines("removeOrganizationMember", args, "user alice (" + alice + ")", "organization Acme (" + org + ")",
                realm, "UNMANAGED", "stays");
        assertEquals(1, keycloak.realm(realm).organizations().get(org).members().count());

        accepts("removeOrganizationMember", args);
        assertEquals(0, keycloak.realm(realm).organizations().get(org).members().count());
    }

    @Test
    void makingAnOrganizationMemberManagedDeclinedThenAccepted() {
        String realm = createOrganizationRealm("Acme");
        String org = organization(realm, "Acme").getId();
        UserRepresentation user = new UserRepresentation();
        user.setUsername("alice");
        user.setEnabled(true);
        String alice;
        try (var response = keycloak.realm(realm).users().create(user)) {
            alice = CreatedResponseUtil.getCreatedId(response);
        }
        keycloak.realm(realm).organizations().get(org).members().addMember(alice).close();
        Map<String, Object> args = Map.of("realm", realm, "organization", "Acme", "userId", alice, "expectedUsername",
                "alice", "membershipType", "MANAGED");

        declines("setOrganizationMembershipType", args, "user alice (" + alice + ")",
                "organization Acme (" + org + ")", realm, "deletes the user account");
        accepts("setOrganizationMembershipType", args);
    }

    /** Creates a top-level group, or a subgroup of {@code parentId}, in the organization; returns its id. */
    String organizationGroup(String realm, String org, String parentId, String name) {
        GroupRepresentation group = new GroupRepresentation();
        group.setName(name);
        var groups = keycloak.realm(realm).organizations().get(org).groups();
        try (var response = parentId == null ? groups.addTopLevelGroup(group)
                : groups.group(parentId).addSubGroup(group)) {
            return CreatedResponseUtil.getCreatedId(response);
        }
    }

    @Test
    void movingAnOrganizationGroupDeclinedThenAccepted() {
        String realm = createOrganizationRealm("Acme");
        String org = organization(realm, "Acme").getId();
        String eng = organizationGroup(realm, org, null, "eng");
        String backend = organizationGroup(realm, org, eng, "backend");
        organizationGroup(realm, org, null, "ops");
        Map<String, Object> args = Map.of("realm", realm, "organization", "Acme", "path", "/eng/backend",
                "parentPath", "/ops");

        declines("moveOrganizationGroup", args, "/eng/backend", "organization Acme (" + org + ")", realm, "/ops");
        assertEquals("/eng/backend",
                keycloak.realm(realm).organizations().get(org).groups().group(backend).toRepresentation(false)
                        .getPath());

        accepts("moveOrganizationGroup", args);
        assertEquals("/ops/backend",
                keycloak.realm(realm).organizations().get(org).groups().group(backend).toRepresentation(false)
                        .getPath());
    }

    @Test
    void deletingAnOrganizationGroupDeclinedThenAccepted() {
        String realm = createOrganizationRealm("Acme");
        String org = organization(realm, "Acme").getId();
        String eng = organizationGroup(realm, org, null, "eng");
        organizationGroup(realm, org, eng, "backend");
        Map<String, Object> args = Map.of("realm", realm, "organization", "Acme", "path", "/eng");

        declines("deleteOrganizationGroup", args, "/eng", "organization Acme (" + org + ")", realm, "1 subgroup",
                "no direct members", "Irreversible");
        assertEquals(1, keycloak.realm(realm).organizations().get(org).groups()
                .getAll(null, null, null, 0, 10, true, false).size());

        accepts("deleteOrganizationGroup", args);
        assertEquals(0, keycloak.realm(realm).organizations().get(org).groups()
                .getAll(null, null, null, 0, 10, true, false).size());
    }

    @Test
    void deletingAnOrganizationDeclinedThenAccepted() {
        String realm = createOrganizationRealm("Acme");
        String org = organization(realm, "Acme").getId();
        Map<String, Object> args = Map.of("realm", realm, "organization", "Acme");

        declines("deleteOrganization", args, "organization Acme (" + org + ")", realm, "0 members", "Irreversible");
        assertEquals(1, keycloak.realm(realm).organizations().list(0, 10).size());

        accepts("deleteOrganization", args);
        assertEquals(0, keycloak.realm(realm).organizations().list(0, 10).size());
    }

    @Test
    void revokingAnOrganizationInvitationDeclinedThenAccepted() {
        String realm = createOrganizationRealm("Acme");
        String org = organization(realm, "Acme").getId();
        try (GenericContainer<?> mailpit = new GenericContainer<>(DockerImageName.parse("axllent/mailpit:v1.27"))
                .withExposedPorts(1025)) {
            mailpit.start();
            String bridge = mailpit.getContainerInfo().getNetworkSettings().getNetworks().get("bridge").getIpAddress();
            RealmRepresentation patch = new RealmRepresentation();
            patch.setSmtpServer(Map.of("host", bridge, "port", "1025", "from", "kc@example.test"));
            keycloak.realm(realm).update(patch);
            keycloak.realm(realm).organizations().get(org).members().inviteUser("dana@example.org", null, null)
                    .close();
        }
        Map<String, Object> args = Map.of("realm", realm, "organization", "Acme", "invitation", "dana@example.org");

        declines("revokeOrganizationInvitation", args, "dana@example.org", "organization Acme (" + org + ")", realm,
                "PENDING", "link stops working");
        assertEquals(1, keycloak.realm(realm).organizations().get(org).invitations().list().size());

        accepts("revokeOrganizationInvitation", args);
        assertEquals(0, keycloak.realm(realm).organizations().get(org).invitations().list().size());
    }

    @Test
    void updatingAProviderWithoutDisablingSendsNoDialog() {
        String alias = createProvider();
        McpStreamableTestClient client = elicitingClient();

        client.when()
                .toolsCall("updateIdentityProvider", Map.of("realm", "acme", "alias", alias, "displayName", "Corp"),
                        response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();

        assertEquals(List.of(), client.snapshot().requests());
        client.disconnect();
        assertEquals("Corp", acme().identityProviders().get(alias).toRepresentation().getDisplayName());
    }

    boolean flowExists(String alias) {
        return acme().flows().getFlows().stream().anyMatch(f -> f.getAlias().equals(alias));
    }

    @Test
    void deleteAuthenticationFlowDeclinedThenAccepted() {
        String alias = tmp();
        acme().flows().copy("browser", Map.of("newName", alias)).close();
        Map<String, Object> args = Map.of("realm", "acme", "alias", alias);

        declines("deleteAuthenticationFlow", args, alias, "acme");
        assertTrue(flowExists(alias));

        accepts("deleteAuthenticationFlow", args);
        assertFalse(flowExists(alias));
    }

    @Test
    void deleteFlowExecutionDeclinedThenAccepted() {
        String alias = tmp();
        acme().flows().copy("browser", Map.of("newName", alias)).close();
        String cookie = acme().flows().getExecutions(alias).getFirst().getId();
        Map<String, Object> args = Map.of("realm", "acme", "flowAlias", alias, "executionId", cookie);

        declines("deleteFlowExecution", args, "Cookie", alias, "acme");
        assertEquals(cookie, acme().flows().getExecutions(alias).getFirst().getId());

        accepts("deleteFlowExecution", args);
        assertTrue(acme().flows().getExecutions(alias).stream().noneMatch(e -> e.getId().equals(cookie)));
    }

    @Test
    void deleteExecutionConfigDeclinedThenAccepted() {
        String alias = tmp();
        acme().flows().copy("browser", Map.of("newName", alias)).close();
        String condition = acme().flows().getExecutions(alias).stream()
                .filter(e -> "conditional-credential".equals(e.getProviderId())).findFirst().orElseThrow().getId();
        Map<String, Object> args = Map.of("realm", "acme", "flowAlias", alias, "executionId", condition);

        declines("deleteExecutionConfig", args, "Condition - credential", alias, "acme");
        assertTrue(hasConfig(alias, condition));

        accepts("deleteExecutionConfig", args);
        assertFalse(hasConfig(alias, condition));
    }

    boolean hasConfig(String alias, String executionId) {
        return acme().flows().getExecutions(alias).stream()
                .anyMatch(e -> e.getId().equals(executionId) && e.getAuthenticationConfig() != null);
    }

    @Test
    void bindRealmFlowDeclinedThenAccepted() {
        String alias = tmp();
        acme().flows().copy("direct grant", Map.of("newName", alias)).close();
        Map<String, Object> args = Map.of("realm", "acme", "slot", "DIRECT_GRANT", "flowAlias", alias);

        declines("bindRealmFlow", args, alias, "DIRECT_GRANT", "acme");
        assertEquals("direct grant", acme().toRepresentation().getDirectGrantFlow());

        accepts("bindRealmFlow", args);
        assertEquals(alias, acme().toRepresentation().getDirectGrantFlow());
    }

    @Test
    void setClientFlowOverrideDeclinedThenAccepted() {
        String alias = tmp();
        acme().flows().copy("browser", Map.of("newName", alias)).close();
        String clientId = createClient();
        Map<String, Object> args = Map.of("realm", "acme", "clientId", clientId, "binding", "BROWSER", "flowAlias",
                alias);

        declines("setClientFlowOverride", args, clientId, alias, "acme");
        assertTrue(browserOverride(clientId).isEmpty());

        accepts("setClientFlowOverride", args);
        assertFalse(browserOverride(clientId).isEmpty());
    }

    @Test
    void disablingARequiredActionDeclinedThenAccepted() {
        RequiredActionProviderRepresentation before = acme().flows().getRequiredAction("VERIFY_PROFILE");
        Map<String, Object> args = Map.of("realm", "acme", "alias", "VERIFY_PROFILE", "enabled", false);
        try {
            declines("updateRequiredAction", args, "VERIFY_PROFILE", "acme");
            assertTrue(acme().flows().getRequiredAction("VERIFY_PROFILE").isEnabled());

            accepts("updateRequiredAction", args);
            assertFalse(acme().flows().getRequiredAction("VERIFY_PROFILE").isEnabled());
        } finally {
            acme().flows().updateRequiredAction("VERIFY_PROFILE", before);
        }
    }

    @Test
    void enablingARequiredActionSendsNoDialog() {
        McpStreamableTestClient client = elicitingClient();

        client.when()
                .toolsCall("updateRequiredAction", Map.of("realm", "acme", "alias", "VERIFY_PROFILE", "enabled", true),
                        response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();

        assertEquals(List.of(), client.snapshot().requests());
        client.disconnect();
    }

    @Test
    void realmSettingsChangeDeclinedThenAccepted() {
        String realm = createRealm();
        Map<String, Object> args = Map.of("realm", realm, "displayName", "After", "enabled", false);

        declines("updateRealmGeneral", args,
                "Change realm " + realm + ": displayName (none) → \"After\"; enabled true → false. Realm-level change.");
        assertTrue(keycloak.realm(realm).toRepresentation().isEnabled());

        accepts("updateRealmGeneral", args);
        assertEquals("After", keycloak.realm(realm).toRepresentation().getDisplayName());
        assertFalse(keycloak.realm(realm).toRepresentation().isEnabled());
    }

    @Test
    void defaultGroupDeclinedThenAccepted() {
        String realm = createRealm();
        GroupRepresentation group = new GroupRepresentation();
        group.setName("staff");
        keycloak.realm(realm).groups().add(group).close();
        Map<String, Object> args = Map.of("realm", realm, "path", "/staff");

        declines("addDefaultGroup", args, "Make group /staff a default group of realm " + realm
                + ": users created from now on join it. Realm-level change.");
        assertTrue(keycloak.realm(realm).getDefaultGroups().isEmpty());

        accepts("addDefaultGroup", args);
        assertEquals("/staff", keycloak.realm(realm).getDefaultGroups().getFirst().getPath());
    }

    @Test
    void smtpSettingsChangeDeclinedThenAccepted() {
        String realm = createRealm();
        Map<String, Object> args = Map.of("realm", realm, "host", "mail.example.test", "from", "kc@example.test");

        declines("updateSmtpSettings", args, "Change SMTP settings of realm " + realm
                + ": host (none) → \"mail.example.test\"; from (none) → \"kc@example.test\". Realm-level change.");
        assertTrue(keycloak.realm(realm).toRepresentation().getSmtpServer().isEmpty());

        accepts("updateSmtpSettings", args);
        assertEquals("mail.example.test", keycloak.realm(realm).toRepresentation().getSmtpServer().get("host"));
    }

    @Test
    void turningEventsOffDeclinedThenAccepted() {
        RealmEventsConfigRepresentation before = acme().getRealmEventsConfig();
        try {
            RealmEventsConfigRepresentation on = acme().getRealmEventsConfig();
            on.setEventsEnabled(true);
            on.setEnabledEventTypes(null);
            acme().updateRealmEventsConfig(on);
            Map<String, Object> args = Map.of("realm", "acme", "eventsEnabled", false);

            declines("updateEventSettings", args, "acme", "login events off");
            assertTrue(acme().getRealmEventsConfig().isEventsEnabled());

            accepts("updateEventSettings", args);
            assertFalse(acme().getRealmEventsConfig().isEventsEnabled());
        } finally {
            EventToolsTest.restore(acme(), before);
        }
    }

    @Test
    void turningEventsOnSendsNoDialog() {
        RealmEventsConfigRepresentation before = acme().getRealmEventsConfig();
        McpStreamableTestClient client = elicitingClient();
        try {
            client.when()
                    .toolsCall("updateEventSettings", Map.of("realm", "acme", "eventsEnabled", true),
                            response -> assertFalse(response.isError(), text(response)))
                    .thenAssertResults();

            assertEquals(List.of(), client.snapshot().requests());
        } finally {
            client.disconnect();
            EventToolsTest.restore(acme(), before);
        }
    }

    @Test
    void clearEventsDeclinedThenAccepted() {
        RealmEventsConfigRepresentation before = acme().getRealmEventsConfig();
        try {
            RealmEventsConfigRepresentation on = acme().getRealmEventsConfig();
            on.setEventsEnabled(true);
            on.setEnabledEventTypes(null);
            acme().updateRealmEventsConfig(on);
            signedInUser(tmp());
            Map<String, Object> args = Map.of("realm", "acme", "kind", "LOGIN");

            declines("clearEvents", args, "acme", "login events");
            assertFalse(acme().getEvents().isEmpty());

            accepts("clearEvents", args);
            assertTrue(acme().getEvents().isEmpty());
        } finally {
            EventToolsTest.restore(acme(), before);
        }
    }

    /** A tmp-cf user signed in once through a tmp-cf client; returns the user's id. */
    String signedInUser(String username) {
        String clientId = tmp();
        SessionToolsTest.createClient(acme(), clientId);
        String userId = SessionToolsTest.createUser(acme(), username);
        SessionToolsTest.signIn(clientId, username, false);
        return userId;
    }

    @Test
    void logoutUserMismatchSendsNoDialog() {
        String userId = signedInUser(tmp());
        McpStreamableTestClient client = elicitingClient();

        client.when()
                .toolsCall("logoutUser", Map.of("realm", "acme", "userId", userId, "expectedUsername", "jdoe"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).endsWith(", not jdoe. Nothing was changed."), text(response));
                })
                .thenAssertResults();

        assertEquals(List.of(), client.snapshot().requests());
        client.disconnect();
        assertEquals(1, acme().users().get(userId).getUserSessions().size());
    }

    @Test
    void logoutUserDeclinedThenAccepted() {
        String username = tmp();
        String userId = signedInUser(username);
        Map<String, Object> args = Map.of("realm", "acme", "userId", userId, "expectedUsername", username);

        declines("logoutUser", args, username, "acme", "1 regular and 0 offline");
        assertEquals(1, acme().users().get(userId).getUserSessions().size());

        accepts("logoutUser", args);
        assertTrue(acme().users().get(userId).getUserSessions().isEmpty());
    }

    @Test
    void logoutRealmDeclined() {
        String userId = signedInUser(tmp());

        declines("logoutRealm", Map.of("realm", "acme"), "acme");

        assertEquals(1, acme().users().get(userId).getUserSessions().size());
    }

    String browserOverride(String clientId) {
        Map<String, String> overrides = acme().clients().findByClientId(clientId).getFirst()
                .getAuthenticationFlowBindingOverrides();
        return overrides == null ? "" : overrides.getOrDefault("browser", "");
    }
}
