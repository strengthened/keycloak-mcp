package io.github.strengthened.keycloakmcp.service;

import java.util.HashMap;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.representations.idm.AuthenticationFlowRepresentation;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;

import io.github.strengthened.keycloakmcp.model.ClientFlowBinding;
import io.github.strengthened.keycloakmcp.model.RealmFlowSlot;
import io.quarkiverse.mcp.server.ToolCallException;

/** Binds authentication flows to realm slots and to client overrides. */
@Singleton
public class AuthenticationFlowBindingService {

    @Inject
    @Caller
    Keycloak keycloak;

    @Inject
    AuthenticationFlowService flows;

    @Inject
    ClientService clients;

    /**
     * Binds a top-level flow to a realm slot and returns the alias it replaces. Keycloak 26.8.3 answers an unknown alias
     * with a 500, so the flow and its type are checked first.
     *
     * @param confirm runs after the checks and before the write; it throws to refuse
     */
    public String bind(String realm, RealmFlowSlot slot, String flowAlias, Runnable confirm) {
        bindable(realm, flowAlias, slot.flowType(), slot.name());
        String previous = slot.alias(KeycloakErrors.call(() -> keycloak.realm(realm).toRepresentation()));
        confirm.run();
        RealmRepresentation update = new RealmRepresentation();
        slot.bind(update, flowAlias);
        KeycloakErrors.run(() -> keycloak.realm(realm).update(update));
        return previous;
    }

    /**
     * Sets a client's flow override to a top-level basic flow, or clears it when {@code flowAlias} is null. Keycloak
     * keeps an override the map leaves out, so clearing sends an empty value.
     *
     * @param confirm runs after the checks and before the write; it throws to refuse
     */
    public void override(String realm, String clientId, ClientFlowBinding binding, String flowAlias,
            Runnable confirm) {
        ClientRepresentation client = clients.find(realm, clientId);
        String flowId = flowAlias == null ? "" : bindable(realm, flowAlias, "basic-flow", binding.name()).getId();
        confirm.run();
        Map<String, String> overrides = client.getAuthenticationFlowBindingOverrides() == null ? new HashMap<>()
                : new HashMap<>(client.getAuthenticationFlowBindingOverrides());
        overrides.put(binding.key(), flowId);
        client.setAuthenticationFlowBindingOverrides(overrides);
        KeycloakErrors.run(() -> keycloak.realm(realm).clients().get(client.getId()).update(client));
    }

    private AuthenticationFlowRepresentation bindable(String realm, String flowAlias, String flowType, String target) {
        AuthenticationFlowRepresentation flow = flows.find(realm, flowAlias);
        if (!flowType.equals(flow.getProviderId())) {
            throw new ToolCallException("Authentication flow " + flowAlias + " is a " + flow.getProviderId() + "; "
                    + target + " takes a " + flowType + ". Nothing was changed.");
        }
        return flow;
    }
}
