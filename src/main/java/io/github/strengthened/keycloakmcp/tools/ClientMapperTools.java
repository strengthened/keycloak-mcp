package io.github.strengthened.keycloakmcp.tools;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.guard.RequireConfirmFlag;
import io.github.strengthened.keycloakmcp.model.ClientDetail;
import io.github.strengthened.keycloakmcp.model.TokenKind;
import io.github.strengthened.keycloakmcp.service.ClientMapperService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

@Singleton
public class ClientMapperTools {

    static final String CLIENT_ID = "Client id as shown in the admin console (not the internal UUID)";

    @Inject
    Confirmation confirmation;

    @Inject
    ClientMapperService clientMappers;

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Add client mapper", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = false), description = "Add a protocol mapper to one OpenID Connect client, so only that client's tokens get the claim it maps (a client scope mapper reaches every client that uses the scope). The mapper type and config keys must be ones listProtocolMapperTypes shows; unknown ones are refused. Returns the client as getClient does. Refused for the master realm and for SAML clients.")
    ClientDetail addClientMapper(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = CLIENT_ID) @NotBlank String clientId,
            @ToolArg(description = "Mapper name, unique in the client, for example tenant") @NotBlank String name,
            @ToolArg(description = "Mapper type id, for example oidc-hardcoded-claim-mapper") @NotBlank String mapperType,
            @ToolArg(description = "Config as string keys and values, e.g. {\"claim.name\": \"tenant\", \"claim.value\": \"acme\", \"access.token.claim\": \"true\"}") @NotNull Map<String, String> config) {
        return clientMappers.addMapper(realm, clientId, name, mapperType, config);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update client mapper", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Update the config of one of an OpenID Connect client's own protocol mappers. Supplied keys change; every other key keeps its value. The name and type cannot change. Config keys must be ones listProtocolMapperTypes shows for the mapper's type. Returns the client as getClient does. Refused for the master realm and for SAML clients.")
    ClientDetail updateClientMapper(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = CLIENT_ID) @NotBlank String clientId,
            @ToolArg(description = "Mapper name") @NotBlank String name,
            @ToolArg(description = "Config keys to change, as string keys and values, e.g. {\"claim.value\": \"globex\"}") @NotNull Map<String, String> config) {
        return clientMappers.updateMapper(realm, clientId, name, config);
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Delete client mapper", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Delete one of an OpenID Connect client's own protocol mappers. Its claim leaves the client's tokens. "
            + Confirmation.ASKS + " Refused for the master realm and for SAML clients.")
    String deleteClientMapper(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = CLIENT_ID) @NotBlank String clientId,
            @ToolArg(description = "Mapper name") @NotBlank String name,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        confirmation.require("deleteClientMapper", elicitation, confirm,
                "Delete protocol mapper " + name + " from client " + clientId + " in realm " + realm
                        + "? Its claim leaves the client's tokens.");
        clientMappers.deleteMapper(realm, clientId, name);
        return "Deleted protocol mapper " + name + " from client " + clientId + " in realm " + realm;
    }

    static final String ROLE_CLIENT_ID = "Client id of the client that owns the role, for a client role; omit for a realm role";
    static final String FULL_SCOPE = " Scope mappings take effect only while the client's fullScopeAllowed is false; with it true, tokens carry every role of the user.";

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Add scope mapping", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Add a realm role, or a role of another client, to the roles an OpenID Connect client may put into its tokens (the client's scope mappings). A role already mapped stays as it is."
            + FULL_SCOPE + " Returns the client as getClient does. Refused for the master realm and for SAML clients.")
    ClientDetail addScopeMapping(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = CLIENT_ID) @NotBlank String clientId,
            @ToolArg(description = "Role name") @NotBlank String role,
            @ToolArg(description = ROLE_CLIENT_ID) Optional<String> roleClientId) {
        return clientMappers.addScopeMapping(realm, clientId, role, roleClientId.orElse(null));
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Remove scope mapping", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Remove a role from an OpenID Connect client's scope mappings, so the client's tokens stop carrying it. A role that is not mapped is refused."
            + FULL_SCOPE + " " + Confirmation.ASKS
            + " Returns the client as getClient does. Refused for the master realm and for SAML clients.")
    ClientDetail removeScopeMapping(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = CLIENT_ID) @NotBlank String clientId,
            @ToolArg(description = "Role name") @NotBlank String role,
            @ToolArg(description = ROLE_CLIENT_ID) Optional<String> roleClientId,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        String owner = roleClientId.orElse(null);
        clientMappers.scopeMapping(realm, clientId, role, owner);
        confirmation.require("removeScopeMapping", elicitation, confirm,
                "Remove role " + role + (owner == null ? "" : " of client " + owner) + " from the scope mappings of client "
                        + clientId + " in realm " + realm + "? Tokens for " + clientId + " stop carrying it.");
        return clientMappers.removeScopeMapping(realm, clientId, role, owner);
    }

    @Tool(title = "Get example token", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Show the claims Keycloak would put into a user's access token, ID token or userinfo response for an OpenID Connect client: roles (after scope mappings and fullScopeAllowed), mapper claims and the scope claim. Use it to find out why an app misses a role or a claim. The result is claims only, not a signed or usable token, and creates no session. Keycloak issues it for a disabled user too and does not check required actions, so it does not show whether the user can sign in. Refused for SAML clients.")
    Map<String, Object> getExampleToken(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = CLIENT_ID) @NotBlank String clientId,
            @ToolArg(description = "User id (UUID)") @NotBlank String userId,
            @ToolArg(description = "ACCESS (default), ID or USERINFO") Optional<TokenKind> kind,
            @ToolArg(description = "Extra client scope names to request, such as optional scopes of the client; the default scopes always apply") Optional<List<@NotBlank String>> scope) {
        return clientMappers.exampleToken(realm, clientId, userId, kind.orElse(TokenKind.ACCESS),
                scope.orElse(List.of()));
    }
}
