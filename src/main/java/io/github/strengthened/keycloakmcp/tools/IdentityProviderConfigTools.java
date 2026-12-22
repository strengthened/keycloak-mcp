package io.github.strengthened.keycloakmcp.tools;

import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.guard.RequireConfirmFlag;
import io.github.strengthened.keycloakmcp.model.CertificateFormat;
import io.github.strengthened.keycloakmcp.model.IdentityProviderCertificate;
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

    @Tool(title = "Export identity provider", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Return the SAML service provider descriptor (XML) of a saml identity provider, to hand to the other party. Other types have none. Its URLs follow the URL this server uses to reach Keycloak, unless Keycloak has a fixed hostname: check them before sending it.")
    String exportIdentityProvider(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Identity provider alias") @NotBlank String alias) {
        return configs.export(realm, alias);
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Reload identity provider keys", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true, openWorldHint = true), description = "Have Keycloak fetch an identity provider's signing keys again, for example after the other party rotated them. It takes an enabled oidc, keycloak-oidc, gitlab, default-trust or saml provider (with useJwksUrl and jwksUrl, or for saml useMetadataDescriptorUrl and metadataDescriptorUrl), google or linkedin-openid-connect (their own URLs); other types are refused. Keycloak requests the URL from its own network. Says whether keys were reloaded. "
            + Confirmation.ASKS + " Refused for the master realm.")
    String reloadIdentityProviderKeys(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Identity provider alias") @NotBlank String alias,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return configs.reloadKeys(realm, alias, url -> confirmation.require("reloadIdentityProviderKeys", elicitation,
                confirm, "Reload the keys of identity provider " + alias + " in realm " + realm + "? "
                        + url.map(target -> "Keycloak fetches " + target + " from its own network.")
                                .orElse("Its config names no keys URL, so Keycloak fetches none.")));
    }

    @Tool(title = "Parse identity provider certificate", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Have Keycloak read a certificate, public key or JWKS and return publicKey, certificate and kid. Stores nothing: write the values with updateIdentityProvider. For saml the config key is signingCertificate; for OIDC types set publicKeySignatureVerifier, publicKeySignatureVerifierKeyId and useJwksUrl=false. Content holding a private key is refused.")
    IdentityProviderCertificate parseIdentityProviderCertificate(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "What content is") @NotNull CertificateFormat format,
            @ToolArg(description = "The PEM or JWKS text; never a private key") @NotBlank String content) {
        return configs.parseCertificate(realm, format, content);
    }
}
