package io.github.strengthened.keycloakmcp.tools;

import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.NotBlank;

import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.guard.RequireConfirmFlag;
import io.github.strengthened.keycloakmcp.service.IdentityProviderConfigService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

@Singleton
public class IdentityProviderConfigTools {

    @Inject
    Confirmation confirmation;

    @Inject
    IdentityProviderConfigService configs;

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Import identity provider config", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true, openWorldHint = true), description = "Have Keycloak fetch an OpenID Connect discovery document or SAML metadata URL and return the identity provider config it reads from it. Creates and changes nothing: pass the config, with clientId and clientSecret, to createIdentityProvider, or the changed keys to updateIdentityProvider. Keycloak requests the URL from its own network. "
            + Confirmation.ASKS + " Refused for the master realm.")
    Map<String, String> importIdentityProviderConfig(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Type id: oidc, keycloak-oidc, oauth2 or saml") @NotBlank String providerId,
            @ToolArg(description = "http or https URL of the document, for example https://idp.example/.well-known/openid-configuration") @NotBlank String url,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return configs.importConfig(realm, providerId, url,
                target -> confirmation.require("importIdentityProviderConfig", elicitation, confirm,
                        "Have Keycloak fetch " + target + " to import a " + providerId
                                + " identity provider config for realm " + realm
                                + "? Keycloak requests it from its own network."));
    }
}
