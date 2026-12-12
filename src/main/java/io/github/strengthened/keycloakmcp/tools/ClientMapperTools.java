package io.github.strengthened.keycloakmcp.tools;

import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.guard.RequireConfirmFlag;
import io.github.strengthened.keycloakmcp.model.ClientDetail;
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
}
