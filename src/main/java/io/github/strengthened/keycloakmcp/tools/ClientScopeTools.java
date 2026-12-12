package io.github.strengthened.keycloakmcp.tools;

import java.util.List;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.RequireConfirmFlag;
import io.github.strengthened.keycloakmcp.model.ClientClientScopes;
import io.github.strengthened.keycloakmcp.model.ClientScopeDetail;
import io.github.strengthened.keycloakmcp.model.ClientScopeInput;
import io.github.strengthened.keycloakmcp.model.ClientScopeSummary;
import io.github.strengthened.keycloakmcp.model.ClientScopeType;
import io.github.strengthened.keycloakmcp.model.ScopeType;
import io.github.strengthened.keycloakmcp.service.ClientScopeService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

@Singleton
public class ClientScopeTools {

    @Inject
    Confirmation confirmation;

    @Inject
    ClientScopeService scopes;

    @Tool(title = "List client scopes", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the client scopes of a realm, OpenID Connect and SAML, with realmDefault telling whether new clients get each one as default, optional or not at all (NONE).")
    List<ClientScopeSummary> listClientScopes(@ToolArg(description = "Realm name") @NotBlank String realm) {
        return scopes.list(realm);
    }

    @Tool(title = "Get client scope", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Get a client scope by name: its settings, protocol mapper names and types, and the realm and client roles mapped to it (client roles keyed by clientId).")
    ClientScopeDetail getClientScope(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Client scope name, for example profile") @NotBlank String name) {
        return scopes.get(realm, name);
    }

    @Tool(title = "Get client's scopes", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the default and optional client scopes of a client, by scope name. Default scopes are always in its tokens; optional ones only when the client requests them with the scope parameter.")
    ClientClientScopes getClientClientScopes(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Client id as shown in the admin console (not the internal UUID)") @NotBlank String clientId) {
        return scopes.forClient(realm, clientId);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Create client scope", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = false), description = "Create an OpenID Connect client scope. Clients request it by name, so pick the name carefully: it cannot be changed later. Refused for the master realm.")
    ClientScopeDetail createClientScope(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Scope name, unique in the realm, for example billing:read") @NotBlank String name,
            @ToolArg(description = "Description shown in the admin console") Optional<String> description,
            @ToolArg(description = "true (default) to list the scope in the token's scope claim") Optional<Boolean> includeInTokenScope,
            @ToolArg(description = "true (default) to show the scope on the consent screen of clients that require consent") Optional<Boolean> displayOnConsentScreen,
            @ToolArg(description = "Text shown on the consent screen, for example Read your invoices") Optional<String> consentScreenText) {
        return scopes.create(realm, name, input(description, includeInTokenScope, displayOnConsentScreen, consentScreenText));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update client scope", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Update an OpenID Connect client scope by name. Only the supplied fields change; the name cannot. Refused for the master realm and for SAML scopes.")
    ClientScopeDetail updateClientScope(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Client scope name") @NotBlank String name,
            @ToolArg(description = "Description shown in the admin console") Optional<String> description,
            @ToolArg(description = "true to list the scope in the token's scope claim") Optional<Boolean> includeInTokenScope,
            @ToolArg(description = "true to show the scope on the consent screen of clients that require consent") Optional<Boolean> displayOnConsentScreen,
            @ToolArg(description = "Text shown on the consent screen") Optional<String> consentScreenText) {
        return scopes.update(realm, name, input(description, includeInTokenScope, displayOnConsentScreen, consentScreenText));
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Delete client scope", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Delete an OpenID Connect client scope by name. Irreversible: every client that had it loses it, and its claims leave their tokens. "
            + Confirmation.ASKS + " Refused for the master realm, for SAML scopes and for Keycloak's built-in scopes.")
    String deleteClientScope(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Client scope name") @NotBlank String name,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        confirmation.require("deleteClientScope", elicitation, confirm,
                "Delete client scope " + name + " in realm " + realm + "? Every client that has it loses it. Irreversible.");
        scopes.delete(realm, name);
        return "Deleted client scope " + name + " in realm " + realm;
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Add client scope to client", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Add an OpenID Connect client scope to a client as DEFAULT (always in its tokens) or OPTIONAL (only when the client requests it with the scope parameter). A scope the client already has as the other type is moved. Refused for the master realm and for SAML scopes.")
    ClientClientScopes addClientScopeToClient(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Client id as shown in the admin console (not the internal UUID)") @NotBlank String clientId,
            @ToolArg(description = "Client scope name") @NotBlank String scope,
            @ToolArg(description = "DEFAULT (always in the client's tokens) or OPTIONAL (only when the client requests it)") @NotNull ClientScopeType type) {
        return scopes.addToClient(realm, clientId, scope, type);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Remove client scope from client", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Remove a client scope from a client, whether it had it as default or optional; succeeds without change if the client does not have it. Refused for the master realm and for SAML scopes.")
    ClientClientScopes removeClientScopeFromClient(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Client id as shown in the admin console (not the internal UUID)") @NotBlank String clientId,
            @ToolArg(description = "Client scope name") @NotBlank String scope) {
        return scopes.removeFromClient(realm, clientId, scope);
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Set realm default client scope", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Set whether every client created from now on in the realm gets an OpenID Connect client scope as default, as optional, or not at all (NONE). Existing clients keep their scopes. Realm-wide change. "
            + Confirmation.ASKS + " Refused for the master realm and for SAML scopes.")
    ClientScopeSummary setRealmDefaultClientScope(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Client scope name") @NotBlank String name,
            @ToolArg(description = "DEFAULT, OPTIONAL or NONE") @NotNull ScopeType type,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        confirmation.require("setRealmDefaultClientScope", elicitation, confirm,
                "Set client scope " + name + " to " + type + " for every new client in realm " + realm
                        + "? Realm-wide change.");
        return scopes.setRealmDefault(realm, name, type);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Add role to client scope", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Map a role to an OpenID Connect client scope: a realm role, or a client role when roleClientId is given. A client that uses the scope can then carry that role in its tokens. Refused for the master realm and for SAML scopes.")
    ClientScopeDetail addClientScopeRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Client scope name") @NotBlank String scope,
            @ToolArg(description = "Role name") @NotBlank String role,
            @ToolArg(description = "Client id that owns the role, for a client role; omit for a realm role") Optional<String> roleClientId) {
        return scopes.addRole(realm, scope, role, roleClientId.orElse(null));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Remove role from client scope", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Remove a role mapping from an OpenID Connect client scope: a realm role, or a client role when roleClientId is given. Refused for the master realm and for SAML scopes.")
    ClientScopeDetail removeClientScopeRole(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Client scope name") @NotBlank String scope,
            @ToolArg(description = "Role name") @NotBlank String role,
            @ToolArg(description = "Client id that owns the role, for a client role; omit for a realm role") Optional<String> roleClientId) {
        return scopes.removeRole(realm, scope, role, roleClientId.orElse(null));
    }

    private static ClientScopeInput input(Optional<String> description, Optional<Boolean> includeInTokenScope,
            Optional<Boolean> displayOnConsentScreen, Optional<String> consentScreenText) {
        return new ClientScopeInput(description.orElse(null), includeInTokenScope.orElse(null),
                displayOnConsentScreen.orElse(null), consentScreenText.orElse(null));
    }
}
