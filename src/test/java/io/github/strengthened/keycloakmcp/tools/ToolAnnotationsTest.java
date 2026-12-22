package io.github.strengthened.keycloakmcp.tools;

import static java.util.Map.entry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import io.github.strengthened.keycloakmcp.McpClients;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkiverse.mcp.server.test.McpAssured.ToolAnnotations;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/**
 * Every tool declares a title and all four behavior hints. A tool missing from {@link #EXPECTED} fails the test, so a
 * new tool cannot ship without them. Runs with the client secret tools on, so every tool is listed.
 */
@QuarkusTest
@TestProfile(ClientSecretsProfile.class)
class ToolAnnotationsTest {

    record Hints(boolean readOnly, boolean destructive, boolean idempotent, boolean openWorld) {
    }

    /** Reads Keycloak. */
    static final Hints READ = new Hints(true, false, true, false);
    /** Reads the project's GitHub docs. */
    static final Hints READ_WEB = new Hints(true, false, true, true);
    /** Adds something new on each call. */
    static final Hints CREATE = new Hints(false, false, false, false);
    /** Adds a link or mapping; a repeat changes nothing. */
    static final Hints ADD = new Hints(false, false, true, false);
    /** Changes or removes existing state; a repeat changes nothing. */
    static final Hints CHANGE = new Hints(false, true, true, false);
    /** Sends something out of Keycloak, such as an email, on each call. */
    static final Hints SEND = new Hints(false, false, false, true);
    /** Changes existing state again on each call. */
    static final Hints STEP = new Hints(false, true, false, false);

    /** Has Keycloak fetch a URL and changes no configuration. */
    static final Hints FETCH = new Hints(false, false, true, true);

    static final Map<String, Hints> EXPECTED = Map.ofEntries(
            // AuthenticationFlowTools
            entry("listAuthenticationFlows", READ),
            entry("getAuthenticationFlow", READ),
            entry("listAuthenticatorTypes", READ),
            entry("createAuthenticationFlow", CREATE),
            entry("copyAuthenticationFlow", CREATE),
            entry("deleteAuthenticationFlow", CHANGE),
            entry("addFlowExecution", CREATE),
            entry("addFlowSubFlow", CREATE),
            entry("updateFlowExecution", CHANGE),
            entry("moveFlowExecution", STEP),
            entry("deleteFlowExecution", CHANGE),
            entry("setExecutionConfig", CHANGE),
            entry("deleteExecutionConfig", CHANGE),
            entry("bindRealmFlow", CHANGE),
            entry("setClientFlowOverride", CHANGE),
            // ClientScopeMapperTools
            entry("listProtocolMapperTypes", READ),
            entry("addClientScopeMapper", CREATE),
            entry("updateClientScopeMapper", CHANGE),
            entry("deleteClientScopeMapper", CHANGE),
            // ClientMapperTools
            entry("addClientMapper", CREATE),
            entry("updateClientMapper", CHANGE),
            entry("deleteClientMapper", CHANGE),
            entry("addScopeMapping", ADD),
            entry("removeScopeMapping", CHANGE),
            entry("getExampleToken", READ),
            // ClientRoleTools
            entry("createClientRole", CREATE),
            entry("updateClientRole", CHANGE),
            entry("deleteClientRole", CHANGE),
            entry("assignClientRole", ADD),
            entry("unassignClientRole", CHANGE),
            // ClientScopeTools
            entry("listClientScopes", READ),
            entry("getClientScope", READ),
            entry("getClientClientScopes", READ),
            entry("createClientScope", CREATE),
            entry("updateClientScope", CHANGE),
            entry("deleteClientScope", CHANGE),
            entry("addClientScopeToClient", ADD),
            entry("removeClientScopeFromClient", CHANGE),
            entry("setRealmDefaultClientScope", CHANGE),
            entry("addClientScopeRole", ADD),
            entry("removeClientScopeRole", CHANGE),
            // ClientTools
            entry("listClients", READ),
            entry("getClient", READ),
            entry("getServiceAccount", READ),
            entry("createClient", CREATE),
            entry("updateClient", CHANGE),
            entry("deleteClient", CHANGE),
            entry("getClientSecret", READ),
            entry("regenerateClientSecret", STEP),
            // DocTools
            entry("listDocs", READ_WEB),
            entry("getDoc", READ_WEB),
            entry("getReleaseNotes", READ_WEB),
            // EventTools
            entry("listEvents", READ),
            entry("listAdminEvents", READ),
            entry("getEventSettings", READ),
            entry("updateEventSettings", CHANGE),
            entry("clearEvents", CHANGE),
            // GroupTools
            entry("listGroups", READ),
            entry("getGroup", READ),
            entry("getGroupEffectiveRoles", READ),
            entry("getGroupMembers", READ),
            entry("createGroup", CREATE),
            entry("addUserToGroup", ADD),
            entry("removeUserFromGroup", CHANGE),
            entry("deleteGroup", CHANGE),
            entry("updateGroup", CHANGE),
            entry("moveGroup", CHANGE),
            entry("assignGroupRole", ADD),
            entry("unassignGroupRole", CHANGE),
            // IdentityProviderConfigTools
            entry("importIdentityProviderConfig", FETCH),
            entry("exportIdentityProvider", READ),
            entry("reloadIdentityProviderKeys", FETCH),
            entry("parseIdentityProviderCertificate", READ),
            // IdentityProviderMapperTools
            entry("listIdentityProviderMapperTypes", READ),
            entry("addIdentityProviderMapper", CREATE),
            entry("updateIdentityProviderMapper", CHANGE),
            entry("deleteIdentityProviderMapper", CHANGE),
            // OrganizationTools
            entry("listOrganizations", READ),
            entry("getOrganization", READ),
            entry("createOrganization", CREATE),
            entry("updateOrganization", CHANGE),
            entry("deleteOrganization", CHANGE),
            entry("listOrganizationMembers", READ),
            entry("getUserOrganizations", READ),
            entry("addOrganizationMember", CREATE),
            entry("removeOrganizationMember", CHANGE),
            entry("linkOrganizationIdentityProvider", CHANGE),
            entry("unlinkOrganizationIdentityProvider", CHANGE),
            entry("listOrganizationInvitations", READ),
            entry("inviteOrganizationMember", SEND),
            entry("resendOrganizationInvitation", SEND),
            entry("revokeOrganizationInvitation", CHANGE),
            entry("setOrganizationMembershipType", CHANGE),
            entry("listOrganizationGroups", READ),
            entry("getOrganizationGroup", READ),
            entry("getOrganizationGroupMembers", READ),
            entry("createOrganizationGroup", CREATE),
            entry("updateOrganizationGroup", CHANGE),
            entry("moveOrganizationGroup", CHANGE),
            entry("deleteOrganizationGroup", CHANGE),
            entry("addOrganizationGroupMember", ADD),
            entry("removeOrganizationGroupMember", CHANGE),
            // IdentityProviderTools
            entry("listIdentityProviderTypes", READ),
            entry("listIdentityProviders", READ),
            entry("getIdentityProvider", READ),
            entry("createIdentityProvider", CREATE),
            entry("updateIdentityProvider", CHANGE),
            entry("deleteIdentityProvider", CHANGE),
            // RealmTools
            entry("listRealms", READ),
            entry("getServerVersion", READ),
            entry("getRealm", READ),
            entry("createRealm", CREATE),
            entry("deleteRealm", CHANGE),
            // RealmExtrasTools
            entry("listRealmKeys", READ),
            entry("addDefaultGroup", ADD),
            entry("removeDefaultGroup", CHANGE),
            entry("updateSmtpSettings", CHANGE),
            entry("clearSmtpSettings", CHANGE),
            entry("testSmtpSettings", SEND),
            // RealmSettingsTools
            entry("updateRealmGeneral", CHANGE),
            entry("updateRealmLogin", CHANGE),
            entry("updateRealmSessions", CHANGE),
            entry("updateBruteForce", CHANGE),
            entry("updateRealmTokens", CHANGE),
            entry("setPasswordPolicy", CHANGE),
            entry("updateRealmThemes", CHANGE),
            entry("setUnmanagedAttributePolicy", CHANGE),
            // RequiredActionTools
            entry("listRequiredActions", READ),
            entry("getRequiredAction", READ),
            entry("updateRequiredAction", CHANGE),
            entry("moveRequiredAction", STEP),
            entry("setRequiredActionConfig", CHANGE),
            entry("deleteRequiredActionConfig", CHANGE),
            // RoleTools
            entry("listRealmRoles", READ),
            entry("listClientRoles", READ),
            entry("getRole", READ),
            entry("createRealmRole", CREATE),
            entry("assignRealmRole", ADD),
            entry("unassignRealmRole", CHANGE),
            entry("updateRealmRole", CHANGE),
            entry("addCompositeRole", ADD),
            entry("removeCompositeRole", CHANGE),
            entry("deleteRealmRole", CHANGE),
            // SessionTools
            entry("listUserSessions", READ),
            entry("listClientSessions", READ),
            entry("getSessionStats", READ),
            entry("deleteSession", CHANGE),
            entry("logoutUser", STEP),
            entry("logoutRealm", STEP),
            // UserTools
            entry("searchUsers", READ),
            entry("countUsers", READ),
            entry("listUserFederatedIdentities", READ),
            entry("linkUserFederatedIdentity", CREATE),
            entry("unlinkUserFederatedIdentity", CHANGE),
            entry("listUserConsents", READ),
            entry("revokeUserConsent", CHANGE),
            entry("setUserCredentialLabel", CHANGE),
            entry("moveUserCredential", CHANGE),
            entry("getUser", READ),
            entry("getUserGroups", READ),
            entry("getUserRoles", READ),
            entry("getUserEffectiveRoles", READ),
            entry("createUser", CREATE),
            entry("updateUser", CHANGE),
            entry("resetPassword", STEP),
            entry("deleteUser", CHANGE),
            // UserHelpdeskTools
            entry("listUserCredentials", READ),
            entry("deleteUserCredential", CHANGE),
            entry("sendActionsEmail", SEND),
            entry("getUserLockout", READ),
            entry("clearUserLockout", CHANGE),
            entry("clearAllLockouts", CHANGE));

    @Test
    void everyToolHasATitleAndItsHints() {
        McpStreamableTestClient client = McpClients.connected();

        client.when()
                .toolsList(page -> {
                    assertEquals(new TreeSet<>(EXPECTED.keySet()),
                            new TreeSet<>(page.tools().stream().map(tool -> tool.name()).toList()),
                            "listed tools differ from EXPECTED; give a new tool its hints and a row here");
                    page.tools().forEach(tool -> {
                        assertTrue(tool.title() != null && !tool.title().isBlank(), tool.name() + " has no title");
                        assertFalse(tool.annotations().isEmpty(), tool.name() + " has no annotations");
                        ToolAnnotations actual = tool.annotations().get();
                        assertEquals(EXPECTED.get(tool.name()), new Hints(actual.readOnlyHint(),
                                actual.destructiveHint(), actual.idempotentHint(), actual.openWorldHint()),
                                tool.name());
                    });
                })
                .thenAssertResults();

        client.disconnect();
    }
}
