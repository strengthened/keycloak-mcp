package io.github.strengthened.keycloakmcp.tools;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.RequireConfirmFlag;
import io.github.strengthened.keycloakmcp.model.IdentityProviderDetail;
import io.github.strengthened.keycloakmcp.model.IdentityProviderInput;
import io.github.strengthened.keycloakmcp.model.IdentityProviderQuery;
import io.github.strengthened.keycloakmcp.model.ProviderCapability;
import io.github.strengthened.keycloakmcp.model.ProviderTypeFilter;
import io.github.strengthened.keycloakmcp.model.IdentityProviderSummary;
import io.github.strengthened.keycloakmcp.model.IdentityProviderType;
import io.github.strengthened.keycloakmcp.service.IdentityProviderService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

@Singleton
public class IdentityProviderTools {

    @Inject
    Confirmation confirmation;

    @Inject
    IdentityProviderService providers;

    @Tool(title = "List identity provider types", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the identity provider types of the Keycloak server: type id (for example oidc, saml, google), display name, and whether it is a social provider.")
    List<IdentityProviderType> listIdentityProviderTypes() {
        return providers.types();
    }

    @Tool(title = "List identity providers", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List the identity providers of a realm: alias, display name, type id and whether it is enabled. Keycloak returns at most 100 unless max says otherwise; page with first and max. Give type or capability, not both.")
    List<IdentityProviderSummary> listIdentityProviders(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Matched against alias and display name: a prefix, *text* for contains, or \"text\" for exact") Optional<String> search,
            @ToolArg(description = "Only providers that can be used this way") Optional<ProviderTypeFilter> type,
            @ToolArg(description = "Only providers with this capability; USER_LINKING: users can link an account to it") Optional<ProviderCapability> capability,
            @ToolArg(description = "true to leave out providers linked to an organization") Optional<Boolean> realmOnly,
            @ToolArg(description = "Number of providers to skip") Optional<@Min(0) Integer> first,
            @ToolArg(description = "Max providers to return; default 100") Optional<@Min(1) Integer> max) {
        return providers.list(realm, new IdentityProviderQuery(search.orElse(null), type.orElse(null),
                capability.orElse(null), realmOnly.orElse(null), first.orElse(null), max.orElse(null)));
    }

    @Tool(title = "Get identity provider", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Show an identity provider by alias: display name, type id, enabled, trustEmail, storeToken, linkOnly, hideOnLogin, addReadTokenRoleOnCreate, first and post broker login flows, its config map, and its mappers with name, type, sync mode and config. A clientSecret in the config is always masked. When the provider sets no first broker login flow, firstBrokerLoginFlowAlias shows the realm's flow, which Keycloak runs then, and firstBrokerLoginFlowFromRealm is true. A mapper without a stored sync mode shows LEGACY, which Keycloak runs then.")
    IdentityProviderDetail getIdentityProvider(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Identity provider alias, for example google") @NotBlank String alias) {
        return providers.get(realm, alias);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Create identity provider", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = false), description = "Create an identity provider in a realm, so users can sign in through it. The type id must be one listIdentityProviderTypes shows. Keycloak checks the config keys and values. A clientSecret in the config is stored and never shown again. Returns the provider as getIdentityProvider does. Refused for the master realm.")
    IdentityProviderDetail createIdentityProvider(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Alias, unique in the realm and part of the broker redirect URI, for example corporate-oidc") @NotBlank String alias,
            @ToolArg(description = "Type id, for example oidc, keycloak-oidc, saml or google") @NotBlank String providerId,
            @ToolArg(description = "Config as string keys and values, e.g. {\"clientId\": \"acme\", \"clientSecret\": \"...\", \"issuer\": \"https://idp.example\", \"authorizationUrl\": \"https://idp.example/auth\", \"tokenUrl\": \"https://idp.example/token\"}") @NotNull Map<String, String> config,
            @ToolArg(description = "Name on the login page") Optional<String> displayName,
            @ToolArg(description = "false to create the provider disabled; default true") Optional<Boolean> enabled,
            @ToolArg(description = "true to treat emails from this provider as verified") Optional<Boolean> trustEmail,
            @ToolArg(description = "true to store the provider's tokens for the user") Optional<Boolean> storeToken,
            @ToolArg(description = "true to allow only linking existing accounts, not signing in") Optional<Boolean> linkOnly,
            @ToolArg(description = "true to hide the provider on the login page") Optional<Boolean> hideOnLogin,
            @ToolArg(description = "true to give users created through the provider the role that reads their stored external token") Optional<Boolean> addReadTokenRoleOnCreate,
            @ToolArg(description = "Flow run after a user's first sign-in through the provider, for example first broker login; unset, the realm's first broker login flow runs") Optional<String> firstBrokerLoginFlowAlias,
            @ToolArg(description = "Flow run after every sign-in through the provider") Optional<String> postBrokerLoginFlowAlias) {
        return providers.create(realm, alias, providerId, config, input(displayName, enabled, trustEmail, storeToken,
                linkOnly, hideOnLogin, addReadTokenRoleOnCreate, firstBrokerLoginFlowAlias, postBrokerLoginFlowAlias));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update identity provider", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Update an identity provider by alias. Supplied fields and config keys change; every other field and key keeps its value, including a stored clientSecret. A config key given as an empty string is removed. The alias and type cannot change. Disabling an enabled provider stops every sign-in through it, so it "
            + Confirmation.ASKS_LOWER + " Returns the provider as getIdentityProvider does. Refused for the master realm.")
    IdentityProviderDetail updateIdentityProvider(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Identity provider alias") @NotBlank String alias,
            @ToolArg(description = "Config keys to change, as string keys and values, e.g. {\"tokenUrl\": \"https://idp.example/v2/token\"}", required = false) Map<String, String> config,
            @ToolArg(description = "Name on the login page") Optional<String> displayName,
            @ToolArg(description = "false to disable the provider (asks the user to confirm), true to enable it") Optional<Boolean> enabled,
            @ToolArg(description = "true to treat emails from this provider as verified") Optional<Boolean> trustEmail,
            @ToolArg(description = "true to store the provider's tokens for the user") Optional<Boolean> storeToken,
            @ToolArg(description = "true to allow only linking existing accounts, not signing in") Optional<Boolean> linkOnly,
            @ToolArg(description = "true to hide the provider on the login page") Optional<Boolean> hideOnLogin,
            @ToolArg(description = "true to give users created through the provider the role that reads their stored external token") Optional<Boolean> addReadTokenRoleOnCreate,
            @ToolArg(description = "Flow run after a user's first sign-in through the provider") Optional<String> firstBrokerLoginFlowAlias,
            @ToolArg(description = "Flow run after every sign-in through the provider") Optional<String> postBrokerLoginFlowAlias,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return providers.update(realm, alias, config == null ? Map.of() : config, input(displayName, enabled,
                trustEmail, storeToken, linkOnly, hideOnLogin, addReadTokenRoleOnCreate, firstBrokerLoginFlowAlias,
                postBrokerLoginFlowAlias),
                () -> confirmation.require("updateIdentityProvider", elicitation, confirm, "Disable identity provider "
                        + alias + " in realm " + realm + "? Every sign-in through it stops.",
                        "Disabling identity provider " + alias + " stops every sign-in through it in realm " + realm
                                + ". Call again with confirm=true to proceed."));
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Delete identity provider", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Delete an identity provider by alias. Users lose their links to it, and it disappears from the login page. "
            + Confirmation.ASKS + " Refused for the master realm.")
    String deleteIdentityProvider(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Identity provider alias") @NotBlank String alias,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        confirmation.require("deleteIdentityProvider", elicitation, confirm,
                "Delete identity provider " + alias + " in realm " + realm + "? Users lose their links to it.");
        providers.delete(realm, alias);
        return "Deleted identity provider " + alias + " in realm " + realm;
    }

    private static IdentityProviderInput input(Optional<String> displayName, Optional<Boolean> enabled,
            Optional<Boolean> trustEmail, Optional<Boolean> storeToken, Optional<Boolean> linkOnly,
            Optional<Boolean> hideOnLogin, Optional<Boolean> addReadTokenRoleOnCreate,
            Optional<String> firstBrokerLoginFlowAlias, Optional<String> postBrokerLoginFlowAlias) {
        return new IdentityProviderInput(displayName.orElse(null), enabled.orElse(null), trustEmail.orElse(null),
                storeToken.orElse(null), linkOnly.orElse(null), hideOnLogin.orElse(null),
                addReadTokenRoleOnCreate.orElse(null),
                firstBrokerLoginFlowAlias.orElse(null), postBrokerLoginFlowAlias.orElse(null));
    }
}
