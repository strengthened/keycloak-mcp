package io.github.strengthened.keycloakmcp.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.representations.idm.AuthenticationFlowRepresentation;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.IdentityProviderRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;

import io.github.strengthened.keycloakmcp.model.ClientFlowBinding;
import io.github.strengthened.keycloakmcp.model.RealmFlowSlot;

/** Finds who runs each authentication flow of a realm. */
@Singleton
public class AuthenticationFlowUsageService {

    @Inject
    @Caller
    Keycloak keycloak;

    /**
     * Who runs each flow, by flow alias, as {@code KeycloakModelUtils.isFlowUsed} checks it: realm slots, client
     * browser and direct grant overrides, identity provider first and post broker login flows.
     */
    Map<String, List<String>> uses(String realm) {
        Map<String, List<String>> uses = new HashMap<>();
        RealmRepresentation realmRep = KeycloakErrors.call(() -> keycloak.realm(realm).toRepresentation());
        for (RealmFlowSlot slot : RealmFlowSlot.values()) {
            use(uses, slot.alias(realmRep), "realm: " + slot);
        }
        Map<String, String> aliasById = KeycloakErrors.call(() -> keycloak.realm(realm).flows().getFlows()).stream()
                .collect(Collectors.toMap(AuthenticationFlowRepresentation::getId,
                        AuthenticationFlowRepresentation::getAlias));
        List<ClientRepresentation> clients = KeycloakErrors.call(() -> keycloak.realm(realm).clients().findAll());
        for (ClientRepresentation client : clients) {
            Map<String, String> overrides = client.getAuthenticationFlowBindingOverrides();
            if (overrides != null) {
                for (ClientFlowBinding binding : ClientFlowBinding.values()) {
                    use(uses, aliasById.get(overrides.get(binding.key())),
                            "client " + client.getClientId() + ": " + binding);
                }
            }
        }
        List<IdentityProviderRepresentation> providers = KeycloakErrors
                .call(() -> keycloak.realm(realm).identityProviders().findAll());
        for (IdentityProviderRepresentation provider : providers) {
            use(uses, provider.getFirstBrokerLoginFlowAlias(),
                    "identity provider " + provider.getAlias() + ": FIRST_BROKER_LOGIN");
            use(uses, provider.getPostBrokerLoginFlowAlias(),
                    "identity provider " + provider.getAlias() + ": POST_BROKER_LOGIN");
        }
        return uses;
    }

    private static void use(Map<String, List<String>> uses, String alias, String user) {
        if (alias != null && !alias.isBlank()) {
            uses.computeIfAbsent(alias, a -> new ArrayList<>()).add(user);
        }
    }
}
