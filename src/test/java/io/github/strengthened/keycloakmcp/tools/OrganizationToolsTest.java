package io.github.strengthened.keycloakmcp.tools;

import static io.github.strengthened.keycloakmcp.tools.IdentityProviderToolsTest.withField;
import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.readTree;
import static io.github.strengthened.keycloakmcp.tools.RealmToolsTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import org.keycloak.admin.client.resource.OrganizationResource;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.representations.idm.IdentityProviderRepresentation;
import org.keycloak.representations.idm.OrganizationDomainRepresentation;
import org.keycloak.representations.idm.OrganizationRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import com.fasterxml.jackson.databind.JsonNode;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;

/** The organization tools in flag mode, each test in its own throwaway realm with organizations on. */
@QuarkusTest
class OrganizationToolsTest {

    @Inject
    Keycloak keycloak;

    String realm;

    @BeforeEach
    void createRealm() {
        RealmRepresentation created = new RealmRepresentation();
        created.setRealm("tmp-org-" + UUID.randomUUID());
        created.setEnabled(true);
        created.setOrganizationsEnabled(true);
        keycloak.realms().create(created);
        realm = created.getRealm();
    }

    @AfterEach
    void deleteRealms() {
        keycloak.realms().findAll().stream().filter(r -> r.getRealm().startsWith("tmp-org-"))
                .forEach(r -> keycloak.realm(r.getRealm()).remove());
    }

    RealmResource kc() {
        return keycloak.realm(realm);
    }

    /** Creates an organization through the admin client and returns its id. */
    String createOrganization(String name, Map<String, List<String>> attributes, String... domains) {
        OrganizationRepresentation org = new OrganizationRepresentation();
        org.setName(name);
        org.setEnabled(true);
        org.setDescription("About " + name);
        org.setAttributes(new HashMap<>(attributes));
        for (String domain : domains) {
            OrganizationDomainRepresentation rep = new OrganizationDomainRepresentation(domain);
            rep.setVerified(true);
            org.addDomain(rep);
        }
        return CreatedResponseUtil.getCreatedId(kc().organizations().create(org));
    }

    OrganizationResource org(String id) {
        return kc().organizations().get(id);
    }

    String createUser(String username) {
        UserRepresentation user = new UserRepresentation();
        user.setUsername(username);
        user.setEmail(username + "@example.org");
        user.setEnabled(true);
        return CreatedResponseUtil.getCreatedId(kc().users().create(user));
    }

    void createProvider(String alias) {
        IdentityProviderRepresentation provider = new IdentityProviderRepresentation();
        provider.setAlias(alias);
        provider.setProviderId("oidc");
        provider.setConfig(new HashMap<>(Map.of("clientId", "x", "clientSecret", "y", "authorizationUrl",
                "https://idp.example/auth", "tokenUrl", "https://idp.example/token")));
        kc().identityProviders().create(provider).close();
    }

    Map<String, Object> args(Object... keysAndValues) {
        Map<String, Object> args = new HashMap<>(Map.of("realm", realm));
        for (int i = 0; i < keysAndValues.length; i += 2) {
            args.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return args;
    }

    @Test
    void listOrganizationsFindsByNameAndByDomain() {
        String acme = createOrganization("Acme", Map.of(), "acme.example");
        createOrganization("Other", Map.of(), "other.example");
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listOrganizations", args(), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals(2, readTree(text(response)).size(), text(response));
                })
                .toolsCall("listOrganizations", args("search", "cm"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode orgs = readTree(text(response));
                    assertEquals(1, orgs.size(), text(response));
                    assertEquals(acme, orgs.get(0).get("id").asText());
                    assertEquals("acme.example", orgs.get(0).get("domains").get(0).asText());
                    assertTrue(orgs.get(0).get("enabled").asBoolean());
                })
                .toolsCall("listOrganizations", args("search", "other.example"), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals("Other", readTree(text(response)).get(0).get("name").asText());
                })
                .toolsCall("listOrganizations", args("first", 1, "max", 1), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals(1, readTree(text(response)).size(), text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void getOrganizationShowsFieldsMembersAndLinksById() {
        String id = createOrganization("Acme", Map.of("tier", List.of("gold")), "acme.example");
        org(id).members().addMember(createUser("alice")).close();
        createProvider("acme-oidc");
        org(id).identityProviders().addIdentityProvider("acme-oidc").close();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getOrganization", args("organization", id), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode org = readTree(text(response));
                    assertEquals(id, org.get("id").asText());
                    assertEquals("Acme", org.get("name").asText());
                    assertEquals("Acme", org.get("alias").asText());
                    assertTrue(org.get("enabled").asBoolean());
                    assertEquals("About Acme", org.get("description").asText());
                    assertEquals("gold", org.get("attributes").get("tier").get(0).asText());
                    JsonNode domain = org.get("domains").get(0);
                    assertEquals("acme.example", domain.get("name").asText());
                    assertTrue(domain.get("verified").asBoolean());
                    assertFalse(domain.get("autoRedirect").asBoolean());
                    assertTrue(domain.get("identityProviderAlias").isNull());
                    assertEquals(1, org.get("memberCount").asLong());
                    JsonNode link = withField(org.get("identityProviders"), "alias", "acme-oidc");
                    assertNotNull(link, text(response));
                    assertTrue(link.get("autoMembership").asBoolean());
                    assertEquals("UNMANAGED", link.get("membershipType").asText());
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void getOrganizationByNameIgnoresAnotherOrganizationsDomain() {
        String named = createOrganization("beta.example", Map.of());
        createOrganization("Owner", Map.of(), "beta.example");
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getOrganization", args("organization", "beta.example"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode org = readTree(text(response));
                    assertEquals(named, org.get("id").asText());
                    assertEquals(0, org.get("domains").size());
                    assertEquals(0, org.get("memberCount").asLong());
                    assertEquals(0, org.get("identityProviders").size());
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void getOrganizationNamesAnUnknownIdOrName() {
        String unknownId = UUID.randomUUID().toString();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("getOrganization", args("organization", "Nope"), response -> {
                    assertTrue(response.isError());
                    assertEquals("Organization Nope not found in realm " + realm, text(response));
                })
                .toolsCall("getOrganization", args("organization", unknownId), response -> {
                    assertTrue(response.isError());
                    assertEquals("Organization " + unknownId + " not found in realm " + realm, text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void aRealmWithoutOrganizationsGetsTheHint() {
        RealmRepresentation rep = kc().toRepresentation();
        rep.setOrganizationsEnabled(false);
        kc().update(rep);
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("listOrganizations", args(), response -> {
                    assertTrue(response.isError());
                    assertEquals("Keycloak returned 404 Not Found: Organizations not enabled for this realm."
                            + " Turn it on with updateRealmGeneralSettings (organizationsEnabled=true).",
                            text(response));
                })
                .toolsCall("getOrganization", args("organization", "Acme"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).endsWith("(organizationsEnabled=true)."), text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }
}
