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

    static Map<String, Object> domain(String name, boolean verified, String identityProviderAlias) {
        Map<String, Object> domain = new HashMap<>(Map.of("name", name, "verified", verified));
        if (identityProviderAlias != null) {
            domain.put("identityProviderAlias", identityProviderAlias);
        }
        return domain;
    }

    @Test
    void createOrganizationSetsEveryField() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("createOrganization", args("name", "Acme", "alias", "acme", "description", "Customer",
                        "redirectUrl", "https://acme.example/home", "attributes", Map.of("tier", List.of("gold")),
                        "domains", List.of(domain("acme.example", true, null), domain("acme.org", false, null))),
                        response -> {
                            assertFalse(response.isError(), text(response));
                            JsonNode org = readTree(text(response));
                            assertEquals("Acme", org.get("name").asText());
                            assertEquals("acme", org.get("alias").asText());
                            assertTrue(org.get("enabled").asBoolean());
                            assertEquals("Customer", org.get("description").asText());
                            assertEquals("https://acme.example/home", org.get("redirectUrl").asText());
                            assertEquals("gold", org.get("attributes").get("tier").get(0).asText());
                            assertTrue(withField(org.get("domains"), "name", "acme.example").get("verified").asBoolean());
                            assertFalse(withField(org.get("domains"), "name", "acme.org").get("verified").asBoolean());
                            assertEquals(0, org.get("memberCount").asLong());
                        })
                .thenAssertResults();
        client.when()
                .toolsCall("getOrganization", args("organization", "Acme"), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals("acme", readTree(text(response)).get("alias").asText());
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void createOrganizationPassesKeycloaksConflictsOn() {
        createOrganization("Acme", Map.of(), "acme.example");
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("createOrganization", args("name", "Acme"), response -> {
                    assertTrue(response.isError());
                    assertEquals("Keycloak returned 409 Conflict: A organization with the same name already exists.",
                            text(response));
                })
                .toolsCall("createOrganization", args("name", "Other", "domains",
                        List.of(domain("acme.example", false, null))), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("Domain acme.example is already linked"), text(response));
                        })
                .thenAssertResults();

        client.disconnect();
        assertEquals(1, kc().organizations().list(0, 10).size());
    }

    @Test
    void updateOrganizationMergesAndKeepsDomainRouting() {
        String id = createOrganization("Acme", Map.of("tier", List.of("gold")), "acme.example");
        createProvider("acme-oidc");
        org(id).identityProviders().addIdentityProvider("acme-oidc").close();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("updateOrganization", args("organization", "Acme", "domains",
                        List.of(domain("acme.example", true, "acme-oidc"))), response -> {
                            assertFalse(response.isError(), text(response));
                            assertEquals("acme-oidc", readTree(text(response)).get("domains").get(0)
                                    .get("identityProviderAlias").asText());
                        })
                .thenAssertResults();
        client.when()
                .toolsCall("updateOrganization", args("organization", id, "description", "Changed", "attributes",
                        Map.of("region", List.of("eu"))), response -> {
                            assertFalse(response.isError(), text(response));
                            JsonNode org = readTree(text(response));
                            assertEquals("Changed", org.get("description").asText());
                            assertEquals("Acme", org.get("name").asText());
                            assertEquals("gold", org.get("attributes").get("tier").get(0).asText());
                            assertEquals("eu", org.get("attributes").get("region").get(0).asText());
                            JsonNode domain = org.get("domains").get(0);
                            assertTrue(domain.get("verified").asBoolean());
                            assertEquals("acme-oidc", domain.get("identityProviderAlias").asText());
                        })
                .thenAssertResults();
        client.when()
                .toolsCall("updateOrganization", args("organization", id, "name", "Acme Corp", "domains",
                        List.of(domain("acme.org", false, null))), response -> {
                            assertFalse(response.isError(), text(response));
                            JsonNode org = readTree(text(response));
                            assertEquals("Acme Corp", org.get("name").asText());
                            assertEquals("Changed", org.get("description").asText());
                            assertEquals("Acme", org.get("alias").asText());
                            assertEquals(1, org.get("domains").size());
                            assertEquals("acme.org", org.get("domains").get(0).get("name").asText());
                        })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void disablingAnOrganizationNeedsConfirmation() {
        String id = createOrganization("Acme", Map.of());
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("updateOrganization", args("organization", "Acme", "enabled", false), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("confirm=true"), text(response));
                })
                .thenAssertResults();
        assertTrue(org(id).toRepresentation().isEnabled());
        client.when()
                .toolsCall("updateOrganization", args("organization", "Acme", "enabled", false, "confirm", true),
                        response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();
        assertFalse(org(id).toRepresentation().isEnabled());
        client.when()
                .toolsCall("updateOrganization", args("organization", "Acme", "enabled", true),
                        response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();
        assertTrue(org(id).toRepresentation().isEnabled());

        client.disconnect();
    }

    @Test
    void organizationWritesRefuseMaster() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("createOrganization", Map.of("realm", "master", "name", "Acme"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).startsWith("createOrganization is refused for the master realm"),
                            text(response));
                })
                .toolsCall("updateOrganization", Map.of("realm", "master", "organization", "Acme"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).startsWith("updateOrganization is refused for the master realm"),
                            text(response));
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void addAndListOrganizationMembers() {
        String id = createOrganization("Acme", Map.of());
        String alice = createUser("alice");
        createUser("bob");
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("addOrganizationMember", args("organization", "Acme", "userId", alice,
                        "expectedUsername", "alice"), response -> {
                            assertFalse(response.isError(), text(response));
                            assertEquals("Added user alice (" + alice + ") to organization Acme (" + id
                                    + ") in realm " + realm, text(response));
                        })
                .thenAssertResults();
        client.when()
                .toolsCall("listOrganizationMembers", args("organization", "Acme"), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode members = readTree(text(response));
                    assertEquals(1, members.size(), text(response));
                    assertEquals(alice, members.get(0).get("id").asText());
                    assertEquals("alice", members.get(0).get("username").asText());
                    assertEquals("alice@example.org", members.get(0).get("email").asText());
                    assertTrue(members.get(0).get("enabled").asBoolean());
                    assertEquals("UNMANAGED", members.get(0).get("membershipType").asText());
                })
                .toolsCall("listOrganizationMembers", args("organization", id, "search", "ali"),
                        response -> assertEquals(1, readTree(text(response)).size(), text(response)))
                .toolsCall("listOrganizationMembers", args("organization", id, "membershipType", "MANAGED"),
                        response -> assertEquals(0, readTree(text(response)).size(), text(response)))
                .toolsCall("getUserOrganizations", args("userId", alice), response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode orgs = readTree(text(response));
                    assertEquals(1, orgs.size(), text(response));
                    assertEquals("Acme", orgs.get(0).get("name").asText());
                })
                .toolsCall("addOrganizationMember", args("organization", "Acme", "userId", alice,
                        "expectedUsername", "alice"), response -> {
                            assertTrue(response.isError());
                            assertEquals("Keycloak returned 409 Conflict: User is already a member of the organization.",
                                    text(response));
                        })
                .toolsCall("addOrganizationMember", args("organization", "Acme", "userId", alice,
                        "expectedUsername", "bob"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).endsWith(", not bob. Nothing was changed."), text(response));
                        })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void removeOrganizationMemberNeedsConfirmationAndKeepsTheUser() {
        String id = createOrganization("Acme", Map.of());
        String alice = createUser("alice");
        String bob = createUser("bob");
        org(id).members().addMember(alice).close();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("removeOrganizationMember", args("organization", "Acme", "userId", alice,
                        "expectedUsername", "alice"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("confirm=true"), text(response));
                        })
                .thenAssertResults();
        assertEquals(1, org(id).members().count());
        client.when()
                .toolsCall("removeOrganizationMember", args("organization", "Acme", "userId", alice,
                        "expectedUsername", "alice", "confirm", true), response -> {
                            assertFalse(response.isError(), text(response));
                            assertEquals("Removed user alice (" + alice + ") from organization Acme (" + id
                                    + ") in realm " + realm + "; the user account stays", text(response));
                        })
                .toolsCall("removeOrganizationMember", args("organization", "Acme", "userId", bob,
                        "expectedUsername", "bob", "confirm", true), response -> {
                            assertTrue(response.isError());
                            assertEquals("User bob (" + bob + ") is not a member of organization Acme (" + id
                                    + ") in realm " + realm + ". Nothing was changed.", text(response));
                        })
                .thenAssertResults();

        client.disconnect();
        assertEquals(0, org(id).members().count());
        assertEquals("alice", kc().users().get(alice).toRepresentation().getUsername());
    }

    @Test
    void memberWritesRefuseMaster() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("addOrganizationMember", Map.of("realm", "master", "organization", "Acme", "userId", "x",
                        "expectedUsername", "x"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith("addOrganizationMember is refused for the master realm"),
                                    text(response));
                        })
                .toolsCall("removeOrganizationMember", Map.of("realm", "master", "organization", "Acme", "userId",
                        "x", "expectedUsername", "x", "confirm", true), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith("removeOrganizationMember is refused for the master realm"),
                                    text(response));
                        })
                .toolsCall("setOrganizationMembershipType", Map.of("realm", "master", "organization", "Acme",
                        "userId", "x", "expectedUsername", "x", "membershipType", "UNMANAGED"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith(
                                    "setOrganizationMembershipType is refused for the master realm"), text(response));
                        })
                .thenAssertResults();

        client.disconnect();
    }

    /** The membership type the admin API reports for a member, through the tool under test's read side. */
    String membershipType(McpStreamableTestClient client, String userId) {
        String[] type = new String[1];
        client.when()
                .toolsCall("listOrganizationMembers", args("organization", "Acme"), response -> {
                    assertFalse(response.isError(), text(response));
                    for (JsonNode member : readTree(text(response))) {
                        if (userId.equals(member.get("id").asText())) {
                            type[0] = member.get("membershipType").asText();
                        }
                    }
                })
                .thenAssertResults();
        return type[0];
    }

    @Test
    void setOrganizationMembershipTypeAsksOnlyForManaged() {
        String id = createOrganization("Acme", Map.of());
        String alice = createUser("alice");
        org(id).members().addMember(alice).close();
        Map<String, Object> managed = args("organization", "Acme", "userId", alice, "expectedUsername", "alice",
                "membershipType", "MANAGED");
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("setOrganizationMembershipType", managed, response -> {
                    assertTrue(response.isError());
                    assertEquals("Making user alice (" + alice + ") a MANAGED member of organization Acme (" + id
                            + ") in realm " + realm + " means Keycloak deletes the user account when alice is removed"
                            + " from the organization or the organization is deleted. Call again with confirm=true"
                            + " to proceed. Nothing was changed.", text(response));
                })
                .thenAssertResults();
        assertEquals("UNMANAGED", membershipType(client, alice));

        Map<String, Object> confirmed = new HashMap<>(managed);
        confirmed.put("confirm", true);
        client.when()
                .toolsCall("setOrganizationMembershipType", confirmed, response -> {
                    assertFalse(response.isError(), text(response));
                    JsonNode member = readTree(text(response));
                    assertEquals(alice, member.get("id").asText());
                    assertEquals("alice", member.get("username").asText());
                    assertEquals("MANAGED", member.get("membershipType").asText());
                })
                .thenAssertResults();
        client.when()
                // unchanged MANAGED does not ask again
                .toolsCall("setOrganizationMembershipType", managed, response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals("MANAGED", readTree(text(response)).get("membershipType").asText());
                })
                .thenAssertResults();
        client.when()
                .toolsCall("setOrganizationMembershipType", args("organization", "Acme", "userId", alice,
                        "expectedUsername", "alice", "membershipType", "UNMANAGED"), response -> {
                            assertFalse(response.isError(), text(response));
                            assertEquals("UNMANAGED", readTree(text(response)).get("membershipType").asText());
                        })
                .thenAssertResults();
        assertEquals("UNMANAGED", membershipType(client, alice));

        client.disconnect();
    }

    @Test
    void setOrganizationMembershipTypeRefusals() {
        String id = createOrganization("Acme", Map.of());
        String other = createOrganization("Other", Map.of());
        String alice = createUser("alice");
        String bob = createUser("bob");
        org(id).members().addMember(alice).close();
        org(other).members().addMember(alice).close();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("setOrganizationMembershipType", args("organization", "Other", "userId", alice,
                        "expectedUsername", "alice", "membershipType", "MANAGED", "confirm", true), response -> {
                            assertFalse(response.isError(), text(response));
                        })
                .thenAssertResults();
        client.when()
                .toolsCall("setOrganizationMembershipType", args("organization", "Acme", "userId", alice,
                        "expectedUsername", "alice", "membershipType", "MANAGED", "confirm", true), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("User is already a managed member of another"
                                    + " organization"), text(response));
                        })
                .toolsCall("setOrganizationMembershipType", args("organization", "Acme", "userId", bob,
                        "expectedUsername", "bob", "membershipType", "UNMANAGED"), response -> {
                            assertTrue(response.isError());
                            assertEquals("User bob (" + bob + ") is not a member of organization Acme (" + id
                                    + ") in realm " + realm + ". Nothing was changed.", text(response));
                        })
                .toolsCall("setOrganizationMembershipType", args("organization", "Acme", "userId", alice,
                        "expectedUsername", "bob", "membershipType", "UNMANAGED"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("alice"), text(response));
                        })
                .toolsCall("setOrganizationMembershipType", args("organization", "Acme", "userId", alice,
                        "expectedUsername", "alice", "membershipType", "managed"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("MANAGED|UNMANAGED"), text(response));
                        })
                .thenAssertResults();
        assertEquals("UNMANAGED", membershipType(client, alice));

        client.disconnect();
    }

    /** The links the admin client sees for an organization, as aliases. */
    List<String> linkedAliases(String id) {
        return org(id).identityProviders().getIdentityProviders().stream().map(IdentityProviderRepresentation::getAlias)
                .toList();
    }

    @Test
    void linkOrganizationIdentityProviderSetsAndChangesTheLink() {
        String id = createOrganization("Acme", Map.of());
        createProvider("acme-oidc");
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("linkOrganizationIdentityProvider", args("organization", "Acme", "alias", "acme-oidc"),
                        response -> {
                            assertFalse(response.isError(), text(response));
                            JsonNode link = withField(readTree(text(response)).get("identityProviders"), "alias",
                                    "acme-oidc");
                            assertNotNull(link, text(response));
                            assertTrue(link.get("autoMembership").asBoolean());
                            assertEquals("UNMANAGED", link.get("membershipType").asText());
                        })
                .thenAssertResults();
        client.when()
                .toolsCall("linkOrganizationIdentityProvider", args("organization", "Acme", "alias", "acme-oidc",
                        "membershipType", "MANAGED"), response -> {
                            assertFalse(response.isError(), text(response));
                            JsonNode links = readTree(text(response)).get("identityProviders");
                            assertEquals(1, links.size(), text(response));
                            assertEquals("MANAGED", links.get(0).get("membershipType").asText());
                        })
                .thenAssertResults();
        client.when()
                .toolsCall("linkOrganizationIdentityProvider", args("organization", "Acme", "alias", "acme-oidc",
                        "autoMembership", false), response -> {
                            assertTrue(response.isError());
                            assertEquals("Keycloak returned 400 Bad Request: Auto-membership must be enabled when"
                                    + " membership type is MANAGED", text(response));
                        })
                .toolsCall("getOrganization", args("organization", id), response -> {
                    JsonNode link = readTree(text(response)).get("identityProviders").get(0);
                    assertEquals("MANAGED", link.get("membershipType").asText());
                    assertTrue(link.get("autoMembership").asBoolean());
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void aNewLinkWhoseSettingsFailIsUndone() {
        String other = createOrganization("Other", Map.of());
        createProvider("acme-oidc");
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("linkOrganizationIdentityProvider", args("organization", "Other", "alias", "acme-oidc",
                        "autoMembership", false, "membershipType", "MANAGED"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("Auto-membership must be enabled"), text(response));
                        })
                .toolsCall("linkOrganizationIdentityProvider", args("organization", "Other", "alias", "nope"),
                        response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).contains("Identity provider not found"), text(response));
                        })
                .thenAssertResults();

        client.disconnect();
        assertEquals(List.of(), linkedAliases(other));
    }

    @Test
    void unlinkOrganizationIdentityProviderKeepsTheProvider() {
        String id = createOrganization("Acme", Map.of());
        createProvider("acme-oidc");
        org(id).identityProviders().addIdentityProvider("acme-oidc").close();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("unlinkOrganizationIdentityProvider", args("organization", "Acme", "alias", "acme-oidc"),
                        response -> {
                            assertFalse(response.isError(), text(response));
                            assertEquals("Unlinked identity provider acme-oidc from organization Acme (" + id
                                    + ") in realm " + realm + "; the provider stays", text(response));
                        })
                .thenAssertResults();
        client.when()
                .toolsCall("unlinkOrganizationIdentityProvider", args("organization", "Acme", "alias", "acme-oidc"),
                        response -> assertTrue(response.isError()))
                .thenAssertResults();

        client.disconnect();
        assertEquals(List.of(), linkedAliases(id));
        assertEquals("acme-oidc", kc().identityProviders().get("acme-oidc").toRepresentation().getAlias());
    }

    @Test
    void updateIdentityProviderKeepsTheProvidersOrganizationLink() {
        String id = createOrganization("Acme", Map.of());
        createProvider("acme-oidc");
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("linkOrganizationIdentityProvider", args("organization", id, "alias", "acme-oidc",
                        "autoMembership", false), response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();
        client.when()
                .toolsCall("updateIdentityProvider", args("alias", "acme-oidc", "displayName", "Renamed"),
                        response -> assertFalse(response.isError(), text(response)))
                .thenAssertResults();
        client.when()
                .toolsCall("getOrganization", args("organization", id), response -> {
                    JsonNode link = withField(readTree(text(response)).get("identityProviders"), "alias",
                            "acme-oidc");
                    assertNotNull(link, text(response));
                    assertFalse(link.get("autoMembership").asBoolean(), text(response));
                    assertEquals("UNMANAGED", link.get("membershipType").asText());
                })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void linkWritesRefuseMaster() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("linkOrganizationIdentityProvider", Map.of("realm", "master", "organization", "Acme",
                        "alias", "x"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith(
                                    "linkOrganizationIdentityProvider is refused for the master realm"), text(response));
                        })
                .toolsCall("unlinkOrganizationIdentityProvider", Map.of("realm", "master", "organization", "Acme",
                        "alias", "x"), response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith(
                                    "unlinkOrganizationIdentityProvider is refused for the master realm"),
                                    text(response));
                        })
                .thenAssertResults();

        client.disconnect();
    }

    @Test
    void deleteOrganizationNeedsConfirmationAndKeepsUnmanagedMembers() {
        String id = createOrganization("Acme", Map.of());
        String alice = createUser("alice");
        org(id).members().addMember(alice).close();
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsCall("deleteOrganization", args("organization", "Acme"), response -> {
                    assertTrue(response.isError());
                    assertTrue(text(response).contains("confirm=true"), text(response));
                })
                .thenAssertResults();
        assertEquals(1, kc().organizations().list(0, 10).size());
        client.when()
                .toolsCall("deleteOrganization", args("organization", "Acme", "confirm", true), response -> {
                    assertFalse(response.isError(), text(response));
                    assertEquals("Deleted organization Acme (" + id + ") in realm " + realm, text(response));
                })
                .thenAssertResults();
        client.when()
                .toolsCall("deleteOrganization", args("organization", "Acme", "confirm", true), response -> {
                    assertTrue(response.isError());
                    assertEquals("Organization Acme not found in realm " + realm, text(response));
                })
                .toolsCall("deleteOrganization", Map.of("realm", "master", "organization", "Acme", "confirm", true),
                        response -> {
                            assertTrue(response.isError());
                            assertTrue(text(response).startsWith("deleteOrganization is refused for the master realm"),
                                    text(response));
                        })
                .thenAssertResults();

        client.disconnect();
        assertEquals(0, kc().organizations().list(0, 10).size());
        assertEquals("alice", kc().users().get(alice).toRepresentation().getUsername());
    }
}
